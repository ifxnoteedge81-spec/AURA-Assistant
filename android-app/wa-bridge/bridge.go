package wabridge

import (
	"context"
	"database/sql"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/proto/waE2E"
	waHistorySync "go.mau.fi/whatsmeow/proto/waHistorySync"
	"go.mau.fi/whatsmeow/store"
	"go.mau.fi/whatsmeow/store/sqlstore"
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
	waLog "go.mau.fi/whatsmeow/util/log"
	"google.golang.org/protobuf/proto"
	_ "modernc.org/sqlite"
)

type EventCallback interface {
	OnStatus(status string)
	OnPairingCode(code string)
	OnProgress(task string, percent int32, etaSeconds int32, detail string)
	OnIncomingMessage(jsonPayload string)
	OnOwnerManualMessage(chatJid string, text string)
	OnHistoryBatch(jsonPayload string)
	OnLog(level string, msg string)
}

type bridgeLogger struct {
	module string
}

func (l *bridgeLogger) Errorf(msg string, args ...any) {
	emitLog("ERROR", "["+l.module+"] "+fmt.Sprintf(msg, args...))
}

func (l *bridgeLogger) Warnf(msg string, args ...any) {
	emitLog("WARN", "["+l.module+"] "+fmt.Sprintf(msg, args...))
}

func (l *bridgeLogger) Infof(msg string, args ...any) {
	text := fmt.Sprintf(msg, args...)
	if strings.Contains(text, "Pair") || strings.Contains(text, "Connect") || strings.Contains(text, "Error") || strings.Contains(text, "login") || strings.Contains(text, "QR") {
		emitLog("INFO", "["+l.module+"] "+text)
	}
}

func (l *bridgeLogger) Debugf(msg string, args ...any) {}

func (l *bridgeLogger) Sub(module string) waLog.Logger {
	return &bridgeLogger{module: l.module + "/" + module}
}

type incomingPayload struct {
	MsgID               string   `json:"msgId"`
	ChatJid             string   `json:"chatJid"`
	CanonicalChatJid    string   `json:"canonicalChatJid"`
	SenderJid           string   `json:"senderJid"`
	RawSenderJid        string   `json:"rawSenderJid"`
	SenderAltJid        string   `json:"senderAltJid"`
	SenderPhone         string   `json:"senderPhone"`
	SenderName          string   `json:"senderName"`
	SavedContactName    string   `json:"savedContactName"`
	GroupName           string   `json:"groupName"`
	Text                string   `json:"text"`
	MatchedURL          string   `json:"matchedUrl"`
	MediaKind           string   `json:"mediaKind"`
	AudioPath           string   `json:"audioPath"`
	AudioMime           string   `json:"audioMime"`
	AudioSeconds        uint32   `json:"audioSeconds"`
	IsPtt               bool     `json:"isPtt"`
	MediaPath           string   `json:"mediaPath"`
	MediaMime           string   `json:"mediaMime"`
	MediaWidth          uint32   `json:"mediaWidth"`
	MediaHeight         uint32   `json:"mediaHeight"`
	MediaDurationSec    uint32   `json:"mediaDurationSec"`
	FileName            string   `json:"fileName"`
	IsGroup             bool     `json:"isGroup"`
	IsStory             bool     `json:"isStory"`
	IsChannel           bool     `json:"isChannel"`
	ChannelName         string   `json:"channelName"`
	IsSelfChat          bool     `json:"isSelfChat"`
	IsFromMe            bool     `json:"isFromMe"`
	IsDirectlyAddressed bool     `json:"isDirectlyAddressed"`
	IsQuotingBot        bool     `json:"isQuotingBot"`
	SenderIsAdmin       bool     `json:"senderIsAdmin"`
	BotIsAdmin          bool     `json:"botIsAdmin"`
	QuotedStanzaID      string   `json:"quotedStanzaId"`
	QuotedSenderJid     string   `json:"quotedSenderJid"`
	QuotedText          string   `json:"quotedText"`
	ReactionEmoji       string   `json:"reactionEmoji"`
	MentionedJids       []string `json:"mentionedJids"`
}

type contactSummary struct {
	JID      string `json:"jid"`
	Phone    string `json:"phone"`
	Name     string `json:"name"`
	PushName string `json:"pushName"`
}

type groupSummary struct {
	JID              string `json:"jid"`
	Name             string `json:"name"`
	ParticipantCount int    `json:"participantCount"`
}

type channelSummary struct {
	JID             string `json:"jid"`
	Name            string `json:"name"`
	SubscriberCount int    `json:"subscriberCount"`
	Description     string `json:"description"`
}

type channelPostSummary struct {
	ChannelJid  string `json:"channelJid"`
	ChannelName string `json:"channelName"`
	MsgID       string `json:"msgId"`
	Text        string `json:"text"`
	MediaKind   string `json:"mediaKind"`
	TimestampMs int64  `json:"timestampMs"`
	ViewsCount  int    `json:"viewsCount"`
}

type historyTurnPayload struct {
	ChatJid     string `json:"chatJid"`
	Role        string `json:"role"`
	Text        string `json:"text"`
	TimestampMs int64  `json:"timestampMs"`
}

type historyBatchPayload struct {
	Contacts []contactSummary     `json:"contacts"`
	Turns    []historyTurnPayload `json:"turns"`
}

var (
	mu              sync.Mutex
	client          *whatsmeow.Client
	container       *sqlstore.Container
	callback        EventCallback
	pairCancel      context.CancelFunc
	sentMsgIDs      = make(map[string]int64)
	sentMsgList     []string
	recentRawMsgs   = make(map[string]*waE2E.Message)
	recentRawMsgIDs []string
	channelNames    = make(map[string]string)
	lastForceReconn atomic.Int64
	lastActivityMs  atomic.Int64
	lastConnTryMs   atomic.Int64
	mediaCacheDir   string
)

func SetMediaCacheDir(dir string) {
	clean := strings.TrimSpace(dir)
	if clean != "" {
		_ = os.MkdirAll(clean, 0755)
	}
	mu.Lock()
	mediaCacheDir = clean
	mu.Unlock()
}

func sanitizeFileID(raw string) string {
	var b strings.Builder
	for _, r := range raw {
		if (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') || (r >= '0' && r <= '9') || r == '_' || r == '-' {
			b.WriteRune(r)
		}
	}
	res := b.String()
	if res == "" {
		return fmt.Sprintf("%d", time.Now().UnixMilli())
	}
	if len(res) > 48 {
		return res[:48]
	}
	return res
}

func pruneMediaCacheDir(dir string, maxFiles int) {
	entries, err := os.ReadDir(dir)
	if err != nil || len(entries) <= maxFiles {
		return
	}
	type fileAge struct {
		path    string
		modTime time.Time
	}
	var items []fileAge
	for _, e := range entries {
		if e.IsDir() {
			continue
		}
		if info, err := e.Info(); err == nil {
			items = append(items, fileAge{path: filepath.Join(dir, e.Name()), modTime: info.ModTime()})
		}
	}
	if len(items) <= maxFiles {
		return
	}
	sort.Slice(items, func(i, j int) bool {
		return items[i].modTime.Before(items[j].modTime)
	})
	removeCount := len(items) - maxFiles
	for i := 0; i < removeCount; i++ {
		_ = os.Remove(items[i].path)
	}
}

type downloadedMediaInfo struct {
	AudioPath        string
	AudioMime        string
	AudioSeconds     uint32
	IsPtt            bool
	MediaPath        string
	MediaMime        string
	MediaWidth       uint32
	MediaHeight      uint32
	MediaDurationSec uint32
	FileName         string
}

func rememberRawMsg(id string, msg *waE2E.Message) {
	if id == "" || msg == nil {
		return
	}
	cloned, ok := proto.Clone(msg).(*waE2E.Message)
	if !ok || cloned == nil {
		return
	}
	mu.Lock()
	defer mu.Unlock()
	if _, exists := recentRawMsgs[id]; !exists {
		recentRawMsgIDs = append(recentRawMsgIDs, id)
	}
	recentRawMsgs[id] = cloned
	if len(recentRawMsgIDs) > 250 {
		oldest := recentRawMsgIDs[0]
		recentRawMsgIDs = recentRawMsgIDs[1:]
		delete(recentRawMsgs, oldest)
	}
}

func getCachedRawMsg(id string) *waE2E.Message {
	if id == "" {
		return nil
	}
	mu.Lock()
	defer mu.Unlock()
	m := recentRawMsgs[id]
	if m == nil {
		return nil
	}
	if cloned, ok := proto.Clone(m).(*waE2E.Message); ok {
		return cloned
	}
	return nil
}

func tryDownloadIncomingMedia(cli *whatsmeow.Client, raw *waE2E.Message, msgID string, isStory bool) downloadedMediaInfo {
	var out downloadedMediaInfo
	msg := unwrapMessage(raw)
	if msg == nil {
		return out
	}

	var dlTarget whatsmeow.DownloadableMessage
	var fileLen uint64
	var maxBytes uint64
	var defExt string
	var isAudio bool

	if aud := msg.GetAudioMessage(); aud != nil {
		dlTarget = aud
		out.AudioMime = aud.GetMimetype()
		if out.AudioMime == "" {
			out.AudioMime = "audio/ogg; codecs=opus"
		}
		out.MediaMime = out.AudioMime
		out.AudioSeconds = aud.GetSeconds()
		out.MediaDurationSec = aud.GetSeconds()
		out.IsPtt = aud.GetPTT()
		fileLen = aud.GetFileLength()
		maxBytes = 10 * 1024 * 1024
		defExt = ".ogg"
		isAudio = true
	} else if img := msg.GetImageMessage(); img != nil {
		dlTarget = img
		out.MediaMime = img.GetMimetype()
		if out.MediaMime == "" {
			out.MediaMime = "image/jpeg"
		}
		out.MediaWidth = img.GetWidth()
		out.MediaHeight = img.GetHeight()
		fileLen = img.GetFileLength()
		maxBytes = 8 * 1024 * 1024
		defExt = ".jpg"
	} else if vid := msg.GetVideoMessage(); vid != nil {
		dlTarget = vid
		out.MediaMime = vid.GetMimetype()
		if out.MediaMime == "" {
			out.MediaMime = "video/mp4"
		}
		out.MediaWidth = vid.GetWidth()
		out.MediaHeight = vid.GetHeight()
		out.MediaDurationSec = vid.GetSeconds()
		fileLen = vid.GetFileLength()
		maxBytes = 20 * 1024 * 1024
		defExt = ".mp4"
	} else if doc := msg.GetDocumentMessage(); doc != nil {
		mimeLower := strings.ToLower(doc.GetMimetype())
		out.FileName = doc.GetFileName()
		out.MediaMime = doc.GetMimetype()
		fileLen = doc.GetFileLength()
		if strings.HasPrefix(mimeLower, "audio/") {
			dlTarget = doc
			out.AudioMime = out.MediaMime
			maxBytes = 10 * 1024 * 1024
			defExt = ".ogg"
			isAudio = true
		} else {
			dlTarget = doc
			maxBytes = 12 * 1024 * 1024
			defExt = filepath.Ext(out.FileName)
			if defExt == "" {
				switch {
				case strings.Contains(mimeLower, "pdf"):
					defExt = ".pdf"
				case strings.Contains(mimeLower, "json"):
					defExt = ".json"
				case strings.HasPrefix(mimeLower, "text/"):
					defExt = ".txt"
				case strings.HasPrefix(mimeLower, "image/"):
					defExt = ".jpg"
				default:
					defExt = ".bin"
				}
			}
		}
	} else if stk := msg.GetStickerMessage(); stk != nil {
		dlTarget = stk
		out.MediaMime = stk.GetMimetype()
		if out.MediaMime == "" {
			out.MediaMime = "image/webp"
		}
		out.MediaWidth = stk.GetWidth()
		out.MediaHeight = stk.GetHeight()
		switch {
		case stk.GetIsAnimated() && stk.GetIsAvatar():
			out.FileName = "animated_avatar_sticker"
		case stk.GetIsAnimated():
			out.FileName = "animated_sticker"
		case stk.GetIsAvatar():
			out.FileName = "avatar_sticker"
		default:
			out.FileName = "static_sticker"
		}
		fileLen = stk.GetFileLength()
		maxBytes = 2 * 1024 * 1024
		defExt = ".webp"
	}

	if dlTarget == nil {
		return out
	}

	mu.Lock()
	cacheDir := mediaCacheDir
	mu.Unlock()
	if cacheDir == "" || cli == nil {
		emitLog("WARN", "Media download skipped: mediaCacheDir empty or client nil")
		return out
	}
	_ = os.MkdirAll(cacheDir, 0755)
	if fileLen > maxBytes {
		emitLog("WARN", fmt.Sprintf("Media too large (%d bytes > %d); metadata only", fileLen, maxBytes))
		return out
	}

	var bytes []byte
	var err error
	for attempt := 0; attempt < 2; attempt++ {
		dlCtx, cancel := context.WithTimeout(context.Background(), 22*time.Second)
		bytes, err = cli.Download(dlCtx, dlTarget)
		cancel()
		if err == nil && len(bytes) > 0 {
			break
		}
		if attempt == 0 {
			time.Sleep(450 * time.Millisecond)
		}
	}
	if err != nil || len(bytes) == 0 {
		if err != nil {
			if isStory {
				emitLog("WARN", "Story media download note: "+err.Error())
			} else {
				emitLog("WARN", "Media download failed: "+err.Error())
			}
		}
		return out
	}

	ext := defExt
	lowerMime := strings.ToLower(out.MediaMime)
	switch {
	case strings.Contains(lowerMime, "mpeg") || strings.Contains(lowerMime, "mp3"):
		ext = ".mp3"
	case strings.Contains(lowerMime, "m4a") || strings.Contains(lowerMime, "aac"):
		ext = ".m4a"
	case strings.Contains(lowerMime, "wav"):
		ext = ".wav"
	case strings.Contains(lowerMime, "png"):
		ext = ".png"
	case strings.Contains(lowerMime, "webp"):
		ext = ".webp"
	case strings.Contains(lowerMime, "jpeg") || strings.Contains(lowerMime, "jpg"):
		ext = ".jpg"
	case strings.Contains(lowerMime, "mp4") || strings.Contains(lowerMime, "video"):
		ext = ".mp4"
	case strings.Contains(lowerMime, "pdf"):
		ext = ".pdf"
	}

	prefix := "media_"
	if isAudio {
		prefix = "voice_"
	}
	outPath := filepath.Join(cacheDir, prefix+sanitizeFileID(msgID)+ext)
	if writeErr := os.WriteFile(outPath, bytes, 0600); writeErr != nil {
		emitLog("WARN", "Media write error: "+writeErr.Error())
		return out
	}
	pruneMediaCacheDir(cacheDir, 35)
	out.MediaPath = outPath
	if isAudio {
		out.AudioPath = outPath
	}
	return out
}

func emitLog(level, msg string) {
	mu.Lock()
	cb := callback
	mu.Unlock()
	if cb != nil {
		cb.OnLog(level, msg)
	}
}

func emitStatus(status string) {
	mu.Lock()
	cb := callback
	mu.Unlock()
	if cb != nil {
		cb.OnStatus(status)
	}
}

func emitProgress(task string, percent int32, etaSeconds int32, detail string) {
	mu.Lock()
	cb := callback
	mu.Unlock()
	if cb != nil {
		cb.OnProgress(task, percent, etaSeconds, detail)
	}
}

func rememberSentMsgID(id string) {
	if id == "" {
		return
	}
	mu.Lock()
	defer mu.Unlock()
	if _, exists := sentMsgIDs[id]; !exists {
		sentMsgList = append(sentMsgList, id)
	}
	sentMsgIDs[id] = time.Now().UnixMilli()
	if len(sentMsgList) > 600 {
		oldest := sentMsgList[0]
		sentMsgList = sentMsgList[1:]
		delete(sentMsgIDs, oldest)
	}
}

func isBotSentMsgID(id string) bool {
	if id == "" {
		return false
	}
	mu.Lock()
	defer mu.Unlock()
	_, ok := sentMsgIDs[id]
	return ok
}

func extractDigits(raw string) string {
	var b strings.Builder
	for _, r := range raw {
		if r >= '0' && r <= '9' {
			b.WriteRune(r)
		}
	}
	return b.String()
}

func unwrapMessage(msg *waE2E.Message) *waE2E.Message {
	for i := 0; i < 8 && msg != nil; i++ {
		if m := msg.GetEphemeralMessage().GetMessage(); m != nil {
			msg = m
			continue
		}
		if m := msg.GetViewOnceMessage().GetMessage(); m != nil {
			msg = m
			continue
		}
		if m := msg.GetViewOnceMessageV2().GetMessage(); m != nil {
			msg = m
			continue
		}
		if m := msg.GetViewOnceMessageV2Extension().GetMessage(); m != nil {
			msg = m
			continue
		}
		if m := msg.GetDocumentWithCaptionMessage().GetMessage(); m != nil {
			msg = m
			continue
		}
		if m := msg.GetDeviceSentMessage().GetMessage(); m != nil {
			msg = m
			continue
		}
		if m := msg.GetEditedMessage().GetMessage(); m != nil {
			msg = m
			continue
		}
		if m := msg.GetGroupMentionedMessage().GetMessage(); m != nil {
			msg = m
			continue
		}
		if m := msg.GetAssociatedChildMessage().GetMessage(); m != nil {
			msg = m
			continue
		}
		if m := msg.GetBotInvokeMessage().GetMessage(); m != nil {
			msg = m
			continue
		}
		if m := msg.GetLottieStickerMessage().GetMessage(); m != nil {
			msg = m
			continue
		}
		if pm := msg.GetProtocolMessage(); pm != nil && pm.GetEditedMessage() != nil {
			msg = pm.GetEditedMessage()
			continue
		}
		break
	}
	return msg
}

func hasLottieStickerWrapper(raw *waE2E.Message) bool {
	cur := raw
	for i := 0; i < 8 && cur != nil; i++ {
		if cur.GetLottieStickerMessage() != nil {
			return true
		}
		if m := cur.GetEphemeralMessage().GetMessage(); m != nil {
			cur = m
			continue
		}
		if m := cur.GetViewOnceMessage().GetMessage(); m != nil {
			cur = m
			continue
		}
		if m := cur.GetViewOnceMessageV2().GetMessage(); m != nil {
			cur = m
			continue
		}
		if m := cur.GetViewOnceMessageV2Extension().GetMessage(); m != nil {
			cur = m
			continue
		}
		if m := cur.GetDeviceSentMessage().GetMessage(); m != nil {
			cur = m
			continue
		}
		if m := cur.GetGroupMentionedMessage().GetMessage(); m != nil {
			cur = m
			continue
		}
		if m := cur.GetAssociatedChildMessage().GetMessage(); m != nil {
			cur = m
			continue
		}
		break
	}
	return false
}

func extractTextAndMedia(raw *waE2E.Message) (text, matchedURL, mediaKind, reactionEmoji string, ctxInfo *waE2E.ContextInfo) {
	isLottie := hasLottieStickerWrapper(raw)
	msg := unwrapMessage(raw)
	if msg == nil {
		if isLottie {
			return "", "", "sticker", "", nil
		}
		return "", "", "text", "", nil
	}
	if r := msg.GetReactionMessage(); r != nil {
		return "", "", "reaction", r.GetText(), nil
	}
	if stk := msg.GetStickerMessage(); stk != nil {
		return "", "", "sticker", "", stk.GetContextInfo()
	}
	if isLottie {
		return "", "", "sticker", "", nil
	}
	if conv := msg.GetConversation(); conv != "" {
		return conv, "", "text", "", nil
	}
	if ext := msg.GetExtendedTextMessage(); ext != nil {
		extraURL := strings.TrimSpace(strings.Join([]string{
			ext.GetMatchedText(),
			ext.GetCanonicalUrl(),
			ext.GetTitle(),
			ext.GetDescription(),
		}, " "))
		return ext.GetText(), extraURL, "text", "", ext.GetContextInfo()
	}
	if img := msg.GetImageMessage(); img != nil {
		return img.GetCaption(), "", "image", "", img.GetContextInfo()
	}
	if vid := msg.GetVideoMessage(); vid != nil {
		if vid.GetGifPlayback() {
			return vid.GetCaption(), "", "gif", "", vid.GetContextInfo()
		}
		return vid.GetCaption(), "", "video", "", vid.GetContextInfo()
	}
	if aud := msg.GetAudioMessage(); aud != nil {
		return "", "", "audio", "", aud.GetContextInfo()
	}
	if doc := msg.GetDocumentMessage(); doc != nil {
		if strings.HasPrefix(strings.ToLower(doc.GetMimetype()), "audio/") {
			return doc.GetCaption(), "", "audio", "", doc.GetContextInfo()
		}
		docText := strings.TrimSpace(strings.Join([]string{doc.GetCaption(), doc.GetFileName()}, " "))
		return docText, "", "document", "", doc.GetContextInfo()
	}
	if btn := msg.GetButtonsMessage(); btn != nil {
		btnText := strings.TrimSpace(strings.Join([]string{btn.GetContentText(), btn.GetFooterText()}, " "))
		return btnText, "", "text", "", btn.GetContextInfo()
	}
	if im := msg.GetInteractiveMessage(); im != nil {
		imText := strings.TrimSpace(strings.Join([]string{im.GetBody().GetText(), im.GetFooter().GetText()}, " "))
		return imText, "", "text", "", im.GetContextInfo()
	}
	return "", "", "text", "", nil
}

func resolveSenderPhoneJID(ctx context.Context, cli *whatsmeow.Client, info types.MessageInfo) types.JID {
	if info.Sender.Server == types.DefaultUserServer {
		return info.Sender.ToNonAD()
	}
	if !info.SenderAlt.IsEmpty() && info.SenderAlt.Server == types.DefaultUserServer {
		return info.SenderAlt.ToNonAD()
	}
	if cli != nil && cli.Store != nil && cli.Store.LIDs != nil && info.Sender.Server == types.HiddenUserServer {
		if pn, err := cli.Store.LIDs.GetPNForLID(ctx, info.Sender.ToNonAD()); err == nil && !pn.IsEmpty() {
			return pn.ToNonAD()
		}
	}
	return info.Sender.ToNonAD()
}

func resolveCanonicalUserJID(ctx context.Context, cli *whatsmeow.Client, chat types.JID, sender types.JID, senderAlt types.JID) types.JID {
	if chat.Server == types.DefaultUserServer {
		return chat.ToNonAD()
	}
	if chat.Server == types.HiddenUserServer {
		if sender.Server == types.DefaultUserServer {
			return sender.ToNonAD()
		}
		if !senderAlt.IsEmpty() && senderAlt.Server == types.DefaultUserServer {
			return senderAlt.ToNonAD()
		}
		if cli != nil && cli.Store != nil && cli.Store.LIDs != nil {
			if pn, err := cli.Store.LIDs.GetPNForLID(ctx, chat.ToNonAD()); err == nil && !pn.IsEmpty() {
				return pn.ToNonAD()
			}
		}
	}
	return chat.ToNonAD()
}

func lookupContactDisplayName(ctx context.Context, cli *whatsmeow.Client, primary types.JID, secondary types.JID) string {
	if cli == nil || cli.Store == nil || cli.Store.Contacts == nil {
		return ""
	}
	for _, target := range []types.JID{primary.ToNonAD(), secondary.ToNonAD()} {
		if target.IsEmpty() {
			continue
		}
		if info, err := cli.Store.Contacts.GetContact(ctx, target); err == nil && info.Found {
			for _, candidate := range []string{info.FullName, info.FirstName, info.BusinessName, info.PushName} {
				clean := strings.TrimSpace(candidate)
				if clean != "" {
					return clean
				}
			}
		}
	}
	return ""
}

func emitHistoryBatch(cb EventCallback, contacts []contactSummary, turns []historyTurnPayload) {
	if cb == nil || (len(contacts) == 0 && len(turns) == 0) {
		return
	}
	payload := historyBatchPayload{
		Contacts: contacts,
		Turns:    turns,
	}
	raw, err := json.Marshal(payload)
	if err != nil {
		return
	}
	cb.OnHistoryBatch(string(raw))
}

func syncAllContactsToCallback(cli *whatsmeow.Client, cb EventCallback) {
	if cli == nil || cli.Store == nil || cli.Store.Contacts == nil || cb == nil {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
	defer cancel()
	all, err := cli.Store.Contacts.GetAllContacts(ctx)
	if err != nil || len(all) == 0 {
		return
	}
	batch := make([]contactSummary, 0, len(all))
	for j, info := range all {
		nonAD := j.ToNonAD()
		canon := nonAD
		if nonAD.Server == types.HiddenUserServer && cli.Store.LIDs != nil {
			if pn, pErr := cli.Store.LIDs.GetPNForLID(ctx, nonAD); pErr == nil && !pn.IsEmpty() {
				canon = pn.ToNonAD()
			}
		}
		if canon.Server != types.DefaultUserServer && canon.Server != types.HiddenUserServer {
			continue
		}
		bestName := strings.TrimSpace(info.FullName)
		if bestName == "" {
			bestName = strings.TrimSpace(info.FirstName)
		}
		if bestName == "" {
			bestName = strings.TrimSpace(info.BusinessName)
		}
		if bestName == "" {
			bestName = strings.TrimSpace(info.PushName)
		}
		phone := ""
		if canon.Server == types.DefaultUserServer {
			phone = canon.User
		}
		batch = append(batch, contactSummary{
			JID:      canon.String(),
			Phone:    phone,
			Name:     bestName,
			PushName: strings.TrimSpace(info.PushName),
		})
		if len(batch) >= 200 {
			emitHistoryBatch(cb, batch, nil)
			batch = batch[:0]
		}
	}
	if len(batch) > 0 {
		emitHistoryBatch(cb, batch, nil)
	}
}

func processHistorySyncEvent(cli *whatsmeow.Client, cb EventCallback, evt *events.HistorySync) {
	if cli == nil || cb == nil || evt == nil || evt.Data == nil {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
	defer cancel()

	var selfID types.JID
	var selfLID types.JID
	if cli.Store != nil && cli.Store.ID != nil {
		selfID = cli.Store.ID.ToNonAD()
		selfLID = cli.Store.LID.ToNonAD()
	}

	contacts := make([]contactSummary, 0, 128)
	turns := make([]historyTurnPayload, 0, 250)
	seenContactJids := make(map[string]bool)

	addContact := func(jidStr, phone, name, pushName string) {
		if jidStr == "" || seenContactJids[jidStr] {
			return
		}
		seenContactJids[jidStr] = true
		contacts = append(contacts, contactSummary{
			JID:      jidStr,
			Phone:    phone,
			Name:     strings.TrimSpace(name),
			PushName: strings.TrimSpace(pushName),
		})
	}

	for _, pn := range evt.Data.GetPushnames() {
		rawID := strings.TrimSpace(pn.GetID())
		pName := strings.TrimSpace(pn.GetPushname())
		if rawID == "" || pName == "" {
			continue
		}
		j, err := types.ParseJID(rawID)
		if err != nil {
			continue
		}
		canon := resolveCanonicalUserJID(ctx, cli, j, types.EmptyJID, types.EmptyJID)
		if canon.Server != types.DefaultUserServer && canon.Server != types.HiddenUserServer {
			continue
		}
		phone := ""
		if canon.Server == types.DefaultUserServer {
			phone = canon.User
		}
		addContact(canon.String(), phone, pName, pName)
	}

	for _, conv := range evt.Data.GetConversations() {
		if conv == nil {
			continue
		}
		rawConvID := strings.TrimSpace(conv.GetID())
		if rawConvID == "" {
			continue
		}
		chatJID, err := types.ParseJID(rawConvID)
		if err != nil {
			continue
		}
		if chatJID.Server == "newsletter" || (chatJID.Server == "broadcast" && chatJID != types.StatusBroadcastJID) {
			continue
		}
		isGroup := chatJID.Server == types.GroupServer
		isStory := chatJID == types.StatusBroadcastJID
		if isStory {
			continue
		}

		canonChat := chatJID.ToNonAD()
		if !isGroup {
			canonChat = resolveCanonicalUserJID(ctx, cli, chatJID, types.EmptyJID, types.EmptyJID)
		}
		isSelf := !isGroup && !selfID.IsEmpty() && (canonChat.User == selfID.User || (!selfLID.IsEmpty() && canonChat.User == selfLID.User))
		if isSelf {
			continue
		}

		if !isGroup && (canonChat.Server == types.DefaultUserServer || canonChat.Server == types.HiddenUserServer) {
			convName := strings.TrimSpace(conv.GetDisplayName())
			if convName == "" {
				convName = strings.TrimSpace(conv.GetName())
			}
			if convName == "" {
				convName = lookupContactDisplayName(ctx, cli, canonChat, chatJID)
			}
			phone := ""
			if canonChat.Server == types.DefaultUserServer {
				phone = canonChat.User
			}
			addContact(canonChat.String(), phone, convName, convName)
		}

		targetChatStr := canonChat.String()
		for _, hMsg := range conv.GetMessages() {
			if hMsg == nil || hMsg.GetMessage() == nil {
				continue
			}
			parsed, pErr := cli.ParseWebMessage(chatJID, hMsg.GetMessage())
			if pErr != nil || parsed == nil || parsed.Message == nil {
				continue
			}
			text, matchedURL, mediaKind, _, _ := extractTextAndMedia(parsed.Message)
			if mediaKind == "reaction" {
				continue
			}
			cleanText := strings.TrimSpace(text)
			if matchedURL != "" && !strings.Contains(cleanText, matchedURL) {
				cleanText = strings.TrimSpace(cleanText + " " + matchedURL)
			}
			if cleanText == "" {
				switch mediaKind {
				case "image":
					cleanText = "[Photo]"
				case "video", "gif":
					cleanText = "[Video]"
				case "audio":
					cleanText = "[Voice Note]"
				case "sticker":
					cleanText = "[Sticker]"
				case "document":
					cleanText = "[Document]"
				}
			}
			if cleanText == "" {
				continue
			}
			role := "user"
			if parsed.Info.IsFromMe {
				role = "owner"
			} else if isGroup {
				sName := strings.TrimSpace(parsed.Info.PushName)
				if sName == "" {
					resolvedS := resolveSenderPhoneJID(ctx, cli, parsed.Info)
					sName = lookupContactDisplayName(ctx, cli, resolvedS, parsed.Info.Sender)
					if sName == "" && resolvedS.User != "" {
						sName = "+" + resolvedS.User
					}
				}
				if sName != "" {
					cleanText = sName + ": " + cleanText
				}
			}
			tsMs := parsed.Info.Timestamp.UnixMilli()
			if tsMs <= 0 {
				tsMs = time.Now().UnixMilli()
			}
			turns = append(turns, historyTurnPayload{
				ChatJid:     targetChatStr,
				Role:        role,
				Text:        cleanText,
				TimestampMs: tsMs,
			})
			if len(turns) >= 220 {
				emitHistoryBatch(cb, contacts, turns)
				contacts = contacts[:0]
				turns = turns[:0]
			}
		}
	}

	if len(contacts) > 0 || len(turns) > 0 {
		emitHistoryBatch(cb, contacts, turns)
	}
	if evt.Data.GetSyncType() != waHistorySync.HistorySync_PUSH_NAME {
		emitLog("INFO", fmt.Sprintf("WhatsApp HistorySync (%s) processed into local DB.", evt.Data.GetSyncType().String()))
	}
}

func handleWhatsAppEvent(rawEvt any) {
	mu.Lock()
	cli := client
	cb := callback
	mu.Unlock()
	if cb == nil || cli == nil {
		return
	}

	switch evt := rawEvt.(type) {
	case *events.PairSuccess:
		emitProgress("pairing", 92, 3, "Pairing verified! Completing encrypted device sync...")
		emitStatus("connecting")
		emitLog("INFO", "PairSuccess for "+evt.ID.String()+" ("+evt.Platform+")")
	case *events.Connected:
		lastActivityMs.Store(time.Now().UnixMilli())
		emitProgress("connected", 100, 0, "WhatsApp Connected & Listening")
		emitStatus("connected")
		emitLog("INFO", "WhatsApp linked and connected online.")
		go syncAllContactsToCallback(cli, cb)
		go func(c *whatsmeow.Client) {
			ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
			defer cancel()
			refreshSubscribedChannelsCache(ctx, c)
		}(cli)
	case *events.HistorySync:
		lastActivityMs.Store(time.Now().UnixMilli())
		go processHistorySyncEvent(cli, cb, evt)
	case *events.Disconnected:
		emitStatus("disconnected")
		emitLog("INFO", "WhatsApp socket disconnected; auto-reconnecting if paired.")
	case *events.ConnectFailure:
		emitProgress("error", 0, 0, fmt.Sprintf("Connect failure: %v", evt.Reason))
		emitStatus("disconnected")
		emitLog("ERROR", fmt.Sprintf("WhatsApp ConnectFailure: reason=%v message=%s", evt.Reason, evt.Message))
	case *events.StreamError:
		emitLog("ERROR", fmt.Sprintf("WhatsApp StreamError: code=%s", evt.Code))
	case *events.LoggedOut:
		emitProgress("error", 0, 0, "Session logged out from WhatsApp")
		emitStatus("logged_out")
		emitLog("ERROR", fmt.Sprintf("WhatsApp session logged out (reason: %v).", evt.Reason))
	case *events.TemporaryBan:
		emitProgress("error", 0, 0, "Temporary ban reported by WhatsApp")
		emitLog("ERROR", fmt.Sprintf("Temporary ban event: code=%v expire=%v", evt.Code, evt.Expire))
	case *events.KeepAliveTimeout:
		if evt.ErrorCount >= 1 && time.Since(evt.LastSuccess) > 20*time.Second {
			emitLog("WARN", fmt.Sprintf("Keepalive timed out x%d; resetting WebSocket...", evt.ErrorCount))
			go cli.ResetConnection()
		}
	case *events.KeepAliveRestored:
		lastActivityMs.Store(time.Now().UnixMilli())
		emitStatus("connected")
		emitLog("INFO", "WhatsApp keepalive restored.")
	case *events.Message:
		lastActivityMs.Store(time.Now().UnixMilli())
		if evt.Message == nil {
			return
		}
		chat := evt.Info.Chat
		isChannel := chat.Server == "newsletter"
		isStory := chat == types.StatusBroadcastJID
		if chat.Server == "broadcast" && !isStory {
			return
		}

		msgID := string(evt.Info.ID)
		if isBotSentMsgID(msgID) {
			return
		}

		if msgID != "" {
			rememberRawMsg(msgID, evt.Message)
		}
		text, matchedURL, mediaKind, reactionEmoji, ctxInfo := extractTextAndMedia(evt.Message)
		if evt.Info.IsFromMe && mediaKind == "reaction" {
			return
		}

		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()

		var selfID types.JID
		var selfLID types.JID
		if cli.Store != nil && cli.Store.ID != nil {
			selfID = cli.Store.ID.ToNonAD()
			selfLID = cli.Store.LID.ToNonAD()
			if selfLID.IsEmpty() && cli.Store.LIDs != nil {
				if lid, err := cli.Store.LIDs.GetLIDForPN(ctx, selfID); err == nil && !lid.IsEmpty() {
					selfLID = lid.ToNonAD()
				}
			}
		}

		isSelfChat := !evt.Info.IsGroup && !isStory && !isChannel && (
			(!selfID.IsEmpty() && (chat.User == selfID.User || (!selfLID.IsEmpty() && chat.User == selfLID.User))) ||
				(evt.Info.IsFromMe && !chat.IsEmpty() && chat.ToNonAD().User == evt.Info.Sender.ToNonAD().User))
		if !isSelfChat && !evt.Info.IsGroup && !isStory && !isChannel && chat.Server == types.HiddenUserServer && !selfID.IsEmpty() && cli.Store != nil && cli.Store.LIDs != nil {
			if chatPN, err := cli.Store.LIDs.GetPNForLID(ctx, chat.ToNonAD()); err == nil && !chatPN.IsEmpty() && chatPN.User == selfID.User {
				isSelfChat = true
			}
		}

		resolvedSender := resolveSenderPhoneJID(ctx, cli, evt.Info)
		canonicalChat := chat.ToNonAD()
		if !evt.Info.IsGroup && !isStory && !isChannel {
			canonicalChat = resolveCanonicalUserJID(ctx, cli, chat, resolvedSender, evt.Info.SenderAlt)
		}

		trimmedText := strings.TrimSpace(text)
		if evt.Info.IsFromMe && !isSelfChat && !isChannel {
			if !isStory && !strings.HasPrefix(trimmedText, ".") {
				ownerCapture := text
				if trimmedText == "" {
					switch mediaKind {
					case "image":
						ownerCapture = "[Photo]"
					case "video", "gif":
						ownerCapture = "[Video]"
					case "audio":
						ownerCapture = "[Voice Note]"
					case "sticker":
						ownerCapture = "[Sticker]"
					case "document":
						ownerCapture = "[Document]"
					}
				}
				if strings.TrimSpace(ownerCapture) != "" {
					cb.OnOwnerManualMessage(canonicalChat.String(), ownerCapture)
				}
				return
			}
			if isStory || !strings.HasPrefix(trimmedText, ".") {
				return
			}
		}

		senderPhone := ""
		if !isChannel {
			if resolvedSender.Server == types.DefaultUserServer {
				senderPhone = resolvedSender.User
			} else if !evt.Info.IsGroup && canonicalChat.Server == types.DefaultUserServer {
				senderPhone = canonicalChat.User
			}
		}
		savedContactName := ""
		if !isChannel {
			savedContactName = lookupContactDisplayName(ctx, cli, resolvedSender, evt.Info.Sender)
		}
		channelName := ""
		if isChannel {
			channelKey := chat.ToNonAD().String()
			mu.Lock()
			channelName = channelNames[channelKey]
			mu.Unlock()
			if channelName == "" {
				refreshSubscribedChannelsCache(ctx, cli)
				mu.Lock()
				channelName = channelNames[channelKey]
				mu.Unlock()
			}
			if channelName == "" {
				channelName = strings.TrimSpace(evt.Info.PushName)
			}
			if channelName == "" {
				channelName = chat.User
			}
		}

		groupName := ""
		senderIsAdmin := false
		botIsAdmin := false
		isDirectlyAddressed := false

		if evt.Info.IsGroup {
			if gInfo, err := cli.GetGroupInfo(ctx, chat); err == nil && gInfo != nil {
				groupName = gInfo.GroupName.Name
				sNonAD := evt.Info.Sender.ToNonAD()
				sAltNonAD := evt.Info.SenderAlt.ToNonAD()
				for _, p := range gInfo.Participants {
					pNonAD := p.JID.ToNonAD()
					pPhone := p.PhoneNumber.ToNonAD()
					pLID := p.LID.ToNonAD()
					isBot := (!selfID.IsEmpty() && (pNonAD.User == selfID.User || pPhone.User == selfID.User)) ||
						(!selfLID.IsEmpty() && (pNonAD.User == selfLID.User || pLID.User == selfLID.User))
					if isBot {
						if !pLID.IsEmpty() {
							selfLID = pLID
						} else if pNonAD.Server == types.HiddenUserServer {
							selfLID = pNonAD
						}
						if p.IsAdmin || p.IsSuperAdmin {
							botIsAdmin = true
						}
					}
					isSender := (pNonAD.User != "" && (pNonAD.User == sNonAD.User || pNonAD.User == resolvedSender.User || (!sAltNonAD.IsEmpty() && pNonAD.User == sAltNonAD.User))) ||
						(pPhone.User != "" && (pPhone.User == resolvedSender.User || pPhone.User == sNonAD.User)) ||
						(pLID.User != "" && (pLID.User == sNonAD.User || (!sAltNonAD.IsEmpty() && pLID.User == sAltNonAD.User)))
					if isSender && (p.IsAdmin || p.IsSuperAdmin) {
						senderIsAdmin = true
					}
				}
			}
			if evt.Info.IsFromMe && botIsAdmin {
				senderIsAdmin = true
			}
		}

		quotedStanzaID := ""
		quotedSenderJid := ""
		quotedText := ""
		isQuotingBot := false
		var mentionedJids []string
		if ctxInfo != nil {
			quotedStanzaID = ctxInfo.GetStanzaID()
			quotedSenderJid = ctxInfo.GetParticipant()
			if quotedSenderJid != "" {
				if qJID, err := types.ParseJID(quotedSenderJid); err == nil {
					quotedSenderJid = qJID.ToNonAD().String()
				}
			}
			if quotedStanzaID != "" && isBotSentMsgID(quotedStanzaID) {
				isQuotingBot = true
				isDirectlyAddressed = true
			}
			if qm := ctxInfo.GetQuotedMessage(); qm != nil {
				qt, qUrl, qKind, _, _ := extractTextAndMedia(qm)
				quotedText = strings.TrimSpace(strings.Join([]string{qt, qUrl}, " "))
				if quotedText == "" {
					switch qKind {
					case "image":
						quotedText = "[Quoted Photo]"
					case "video", "gif":
						quotedText = "[Quoted Video]"
					case "audio":
						quotedText = "[Quoted Voice Note]"
					case "sticker":
						quotedText = "[Quoted Sticker]"
					case "document":
						quotedText = "[Quoted Document]"
					}
				}
			}
			for _, m := range ctxInfo.GetMentionedJID() {
				if m != "" {
					mentionedJids = append(mentionedJids, m)
				}
				if !selfID.IsEmpty() {
					if mJID, err := types.ParseJID(m); err == nil {
						if mJID.User == selfID.User || (!selfLID.IsEmpty() && mJID.User == selfLID.User) {
							isDirectlyAddressed = true
						}
					}
				}
			}
			if !selfID.IsEmpty() && quotedSenderJid != "" {
				if qJID, err := types.ParseJID(quotedSenderJid); err == nil {
					if qJID.User == selfID.User || (!selfLID.IsEmpty() && qJID.User == selfLID.User) {
						isQuotingBot = true
						isDirectlyAddressed = true
					}
				}
			}
		}

		emitPayload := func(dm downloadedMediaInfo) {
			payload := incomingPayload{
				MsgID:               msgID,
				ChatJid:             chat.String(),
				CanonicalChatJid:    canonicalChat.String(),
				SenderJid:           resolvedSender.String(),
				RawSenderJid:        evt.Info.Sender.ToNonAD().String(),
				SenderAltJid:        evt.Info.SenderAlt.ToNonAD().String(),
				SenderPhone:         senderPhone,
				SenderName:          evt.Info.PushName,
				SavedContactName:    savedContactName,
				GroupName:           groupName,
				Text:                text,
				MatchedURL:          matchedURL,
				MediaKind:           mediaKind,
				AudioPath:           dm.AudioPath,
				AudioMime:           dm.AudioMime,
				AudioSeconds:        dm.AudioSeconds,
				IsPtt:               dm.IsPtt,
				MediaPath:           dm.MediaPath,
				MediaMime:           dm.MediaMime,
				MediaWidth:          dm.MediaWidth,
				MediaHeight:         dm.MediaHeight,
				MediaDurationSec:    dm.MediaDurationSec,
				FileName:            dm.FileName,
				IsGroup:             evt.Info.IsGroup,
				IsStory:             isStory,
				IsChannel:           isChannel,
				ChannelName:         channelName,
				IsSelfChat:          isSelfChat,
				IsFromMe:            evt.Info.IsFromMe,
				IsDirectlyAddressed: isDirectlyAddressed,
				IsQuotingBot:        isQuotingBot,
				SenderIsAdmin:       senderIsAdmin,
				BotIsAdmin:          botIsAdmin,
				QuotedStanzaID:      quotedStanzaID,
				QuotedSenderJid:     quotedSenderJid,
				QuotedText:          quotedText,
				ReactionEmoji:       reactionEmoji,
				MentionedJids:       mentionedJids,
			}
			rawBytes, err := json.Marshal(payload)
			if err != nil {
				return
			}
			cb.OnIncomingMessage(string(rawBytes))
		}

		// Group stickers must emit immediately without waiting for CDN download so Anti-Sticker deletes instantly.
		if evt.Info.IsGroup && mediaKind == "sticker" {
			emitPayload(downloadedMediaInfo{})
			return
		}

		shouldDownloadMedia := (!evt.Info.IsFromMe || isSelfChat || isChannel) &&
			(mediaKind == "audio" || mediaKind == "image" || mediaKind == "video" || mediaKind == "gif" || mediaKind == "document" || mediaKind == "sticker")
		if shouldDownloadMedia {
			go func(c *whatsmeow.Client, m *waE2E.Message, id string, st bool) {
				dm := tryDownloadIncomingMedia(c, m, id, st)
				emitPayload(dm)
			}(cli, evt.Message, msgID, isStory)
			return
		}
		emitPayload(downloadedMediaInfo{})
	}
}

func initStoreAndClient(dbPath string) (*whatsmeow.Client, error) {
	mu.Lock()
	if mediaCacheDir == "" && strings.TrimSpace(dbPath) != "" {
		mediaCacheDir = filepath.Join(filepath.Dir(dbPath), "wa_voice_cache")
		_ = os.MkdirAll(mediaCacheDir, 0755)
	}
	mu.Unlock()
	store.DeviceProps.Os = proto.String("Chrome (Linux)")
	whatsmeow.KeepAliveIntervalMin = 12 * time.Second
	whatsmeow.KeepAliveIntervalMax = 20 * time.Second
	whatsmeow.KeepAliveResponseDeadline = 7 * time.Second
	whatsmeow.KeepAliveMaxFailTime = 30 * time.Second

	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()

	dbLog := &bridgeLogger{module: "DB"}
	dsn := "file:" + dbPath + "?_pragma=foreign_keys(1)&_pragma=journal_mode(WAL)&_pragma=busy_timeout(15000)&_pragma=synchronous(NORMAL)&_pragma=temp_store(MEMORY)"
	sqlDB, err := sql.Open("sqlite", dsn)
	if err != nil {
		return nil, fmt.Errorf("sqlite open failed: %w", err)
	}
	sqlDB.SetMaxOpenConns(1)
	sqlDB.SetMaxIdleConns(1)
	sqlDB.SetConnMaxLifetime(0)

	c := sqlstore.NewWithDB(sqlDB, "sqlite", dbLog)
	if err := c.Upgrade(ctx); err != nil {
		_ = sqlDB.Close()
		return nil, fmt.Errorf("sqlstore upgrade failed: %w", err)
	}

	deviceStore, err := c.GetFirstDevice(ctx)
	if err != nil {
		_ = c.Close()
		return nil, fmt.Errorf("device store failed: %w", err)
	}

	cli := whatsmeow.NewClient(deviceStore, &bridgeLogger{module: "WA"})
	cli.EnableAutoReconnect = true
	cli.AutoTrustIdentity = true
	cli.AddEventHandler(handleWhatsAppEvent)
	lastActivityMs.Store(time.Now().UnixMilli())

	mu.Lock()
	container = c
	client = cli
	mu.Unlock()
	return cli, nil
}

func ReconnectIfNeeded(dbPath string) {
	mu.Lock()
	cli := client
	cb := callback
	mu.Unlock()
	if cli == nil {
		if cb != nil {
			_ = Start(dbPath, cb)
		}
		return
	}
	if cli.Store == nil || cli.Store.ID == nil {
		return
	}
	now := time.Now().UnixMilli()
	if !cli.IsConnected() {
		prev := lastConnTryMs.Load()
		if now-prev >= 6000 && lastConnTryMs.CompareAndSwap(prev, now) {
			emitLog("INFO", "Watchdog reconnecting WhatsApp socket...")
			if err := cli.Connect(); err != nil {
				emitLog("WARN", "Watchdog reconnect note: "+err.Error())
			}
		}
		return
	}
	lastAct := lastActivityMs.Load()
	if lastAct > 0 && now-lastAct > 150_000 {
		lastActivityMs.Store(now)
		emitLog("INFO", "Watchdog refreshing idle WhatsApp WebSocket...")
		cli.ResetConnection()
	}
}

func ForceReconnect(dbPath string) {
	now := time.Now().UnixMilli()
	prev := lastForceReconn.Load()
	if now-prev < 4000 || !lastForceReconn.CompareAndSwap(prev, now) {
		return
	}
	mu.Lock()
	cli := client
	cb := callback
	mu.Unlock()
	if cli == nil {
		if cb != nil {
			_ = Start(dbPath, cb)
		}
		return
	}
	if cli.Store == nil || cli.Store.ID == nil {
		return
	}
	if !cli.IsConnected() {
		emitLog("INFO", "Network restored; reconnecting WhatsApp...")
		if err := cli.Connect(); err != nil {
			emitLog("WARN", "Network reconnect note: "+err.Error())
		}
	} else {
		emitLog("INFO", "Network switched; refreshing WebSocket...")
		cli.ResetConnection()
	}
}

func SetCallback(cb EventCallback) {
	mu.Lock()
	callback = cb
	mu.Unlock()
}

func Start(dbPath string, cb EventCallback) error {
	mu.Lock()
	callback = cb
	if client != nil {
		c := client
		hasID := c.Store != nil && c.Store.ID != nil
		connected := c.IsConnected()
		mu.Unlock()
		if !hasID {
			emitProgress("pairing", 10, 0, "Ready to Pair: Tap Get Code")
			emitStatus("awaiting_pairing")
			return nil
		}
		if !connected {
			emitProgress("connecting", 50, 5, "Reconnecting saved WhatsApp session...")
			emitStatus("connecting")
			return c.Connect()
		}
		emitProgress("connected", 100, 0, "WhatsApp Connected & Listening")
		return nil
	}
	mu.Unlock()

	emitProgress("connecting", 20, 6, "Opening encrypted session store...")
	cli, err := initStoreAndClient(dbPath)
	if err != nil {
		emitProgress("error", 0, 0, err.Error())
		return err
	}

	if cli.Store.ID == nil {
		emitProgress("pairing", 10, 0, "Ready to Pair: Enter phone & tap Get Code")
		emitStatus("awaiting_pairing")
		return nil
	}

	emitProgress("connecting", 65, 4, "Connecting saved WhatsApp session...")
	emitStatus("connecting")
	if err := cli.Connect(); err != nil {
		emitProgress("error", 0, 0, err.Error())
		return fmt.Errorf("connect failed: %w", err)
	}
	return nil
}

func Stop() {
	mu.Lock()
	cli := client
	c := container
	pc := pairCancel
	client = nil
	container = nil
	pairCancel = nil
	mu.Unlock()

	if pc != nil {
		pc()
	}
	if cli != nil {
		cli.Disconnect()
	}
	if c != nil {
		_ = c.Close()
	}
	emitProgress("idle", 0, 0, "Service stopped")
	emitStatus("disconnected")
}

func ResetSession(dbPath string) error {
	Stop()
	for _, suffix := range []string{"", "-wal", "-shm"} {
		_ = os.Remove(dbPath + suffix)
	}
	emitLog("INFO", "Local WhatsApp session database wiped for fresh pairing.")
	emitStatus("awaiting_pairing")
	emitProgress("pairing", 10, 0, "Session reset! Tap Get Code for fresh pairing")
	return nil
}

func Logout() error {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return fmt.Errorf("client not initialized")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	err := cli.Logout(ctx)
	emitStatus("logged_out")
	emitProgress("idle", 0, 0, "Logged out from WhatsApp")
	return err
}

func IsConnected() bool {
	mu.Lock()
	cli := client
	mu.Unlock()
	return cli != nil && cli.IsConnected() && cli.Store.ID != nil
}

func GetSelfJID() string {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil || cli.Store == nil || cli.Store.ID == nil {
		return ""
	}
	return cli.Store.ID.ToNonAD().String()
}

func RequestPairingCode(dbPath string, phone string) (string, error) {
	digits := extractDigits(phone)
	if strings.HasPrefix(digits, "01") && len(digits) == 11 {
		digits = "88" + digits
	}
	if len(digits) < 10 {
		return "", fmt.Errorf("invalid phone number")
	}

	emitProgress("pairing", 15, 10, "Preparing fresh WhatsApp handshake socket...")

	mu.Lock()
	cli := client
	oldCancel := pairCancel
	mu.Unlock()

	if cli != nil && cli.Store != nil && cli.Store.ID != nil {
		return "", fmt.Errorf("device already paired (tap Unlink or Fresh Session Reset first)")
	}

	// Reset any stale unpaired socket so GetQRChannel always binds cleanly before Connect()
	if oldCancel != nil {
		oldCancel()
	}
	if cli != nil {
		cli.Disconnect()
		mu.Lock()
		c := container
		client = nil
		container = nil
		pairCancel = nil
		mu.Unlock()
		if c != nil {
			_ = c.Close()
		}
	}

	emitProgress("pairing", 30, 8, "Initializing device keystore...")
	cli, err := initStoreAndClient(dbPath)
	if err != nil {
		emitProgress("error", 0, 0, err.Error())
		return "", err
	}
	if cli.Store.ID != nil {
		return "", fmt.Errorf("device already paired")
	}

	// Register GetQRChannel BEFORE Connect() (mandatory in whatsmeow)
	qrCtx, cancelQR := context.WithCancel(context.Background())
	mu.Lock()
	pairCancel = cancelQR
	mu.Unlock()

	cleanupFailedPair := func() {
		cancelQR()
		mu.Lock()
		c := container
		curCli := client
		client = nil
		container = nil
		pairCancel = nil
		mu.Unlock()
		if curCli != nil {
			curCli.Disconnect()
		}
		if c != nil {
			_ = c.Close()
		}
	}

	qrChan, err := cli.GetQRChannel(qrCtx)
	if err != nil {
		cleanupFailedPair()
		emitProgress("error", 0, 0, "QR/Pairing channel error: "+err.Error())
		return "", fmt.Errorf("qr channel failed: %w", err)
	}

	emitProgress("pairing", 50, 6, "Opening WebSocket & Noise handshake...")
	if err := cli.Connect(); err != nil {
		cleanupFailedPair()
		emitProgress("error", 0, 0, "WebSocket connect failed: "+err.Error())
		return "", fmt.Errorf("connect failed: %w", err)
	}

	// Wait for the first "code" event proving the Noise handshake & session challenge are live
	handshakeTimer := time.NewTimer(20 * time.Second)
	defer handshakeTimer.Stop()

	handshakeReady := false
	for !handshakeReady {
		select {
		case evt, ok := <-qrChan:
			if !ok {
				cleanupFailedPair()
				emitProgress("error", 0, 0, "Pairing channel closed before handshake completed")
				return "", fmt.Errorf("pairing channel closed early")
			}
			switch evt.Event {
			case "code":
				handshakeReady = true
			case "success":
				emitProgress("connected", 100, 0, "Already paired!")
				return "", fmt.Errorf("device already paired")
			case "timeout":
				cleanupFailedPair()
				return "", fmt.Errorf("handshake timed out")
			case "err-client-outdated":
				cleanupFailedPair()
				return "", fmt.Errorf("whatsmeow client outdated")
			}
		case <-handshakeTimer.C:
			cleanupFailedPair()
			emitProgress("error", 0, 0, "Handshake timeout (check mobile data)")
			return "", fmt.Errorf("handshake timeout waiting for WhatsApp server")
		}
	}

	// Keep draining qrChan asynchronously so whatsmeow finishes PairSuccess -> Connected cleanly
	go func() {
		for evt := range qrChan {
			switch evt.Event {
			case "success":
				emitProgress("pairing", 95, 2, "Code accepted! Syncing WhatsApp keys...")
				emitLog("INFO", "WhatsApp pairing channel confirmed success!")
			case "timeout":
				emitProgress("error", 0, 0, "Pairing code expired (160s). Tap Get Code again.")
				emitLog("WARN", "Pairing code expired after timeout.")
			case "err-client-outdated":
				emitProgress("error", 0, 0, "WhatsApp protocol update required.")
				emitLog("ERROR", "QR channel reported client outdated.")
			}
		}
	}()

	emitProgress("pairing", 80, 3, "Generating 8-digit pairing code for +"+digits+"...")
	pairCtx, cancelPairCall := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancelPairCall()

	code, err := cli.PairPhone(pairCtx, digits, true, whatsmeow.PairClientChrome, "Chrome (Linux)")
	if err != nil {
		cleanupFailedPair()
		emitProgress("error", 0, 0, "PairPhone failed: "+err.Error())
		return "", fmt.Errorf("pair phone failed: %w", err)
	}

	emitProgress("pairing_code", 100, 160, "Code ready! Enter in WhatsApp -> Linked Devices")
	mu.Lock()
	cb := callback
	mu.Unlock()
	if cb != nil {
		cb.OnPairingCode(code)
	}
	return code, nil
}

func MarkRead(chatJid string, senderJid string, msgID string) {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil || msgID == "" {
		return
	}
	chat, err := types.ParseJID(chatJid)
	if err != nil {
		return
	}
	sender := types.EmptyJID
	if senderJid != "" {
		if parsed, err := types.ParseJID(senderJid); err == nil {
			sender = parsed.ToNonAD()
		}
	}
	ctx, cancel := context.WithTimeout(context.Background(), 6*time.Second)
	defer cancel()
	if err := cli.MarkRead(ctx, []types.MessageID{types.MessageID(msgID)}, time.Now(), chat, sender); err != nil {
		emitLog("WARN", fmt.Sprintf("MarkRead error (%s): %v", chatJid, err))
	}
}

func SendStoryReply(targetJid string, participantJid string, storyMsgID string, storyCaption string, replyText string) (string, error) {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return "", fmt.Errorf("client not connected")
	}
	target, err := types.ParseJID(targetJid)
	if err != nil {
		target, err = types.ParseJID(participantJid)
		if err != nil {
			return "", fmt.Errorf("invalid target JID: %w", err)
		}
	}
	target = target.ToNonAD()
	part := target.String()
	if participantJid != "" {
		if pJID, pErr := types.ParseJID(participantJid); pErr == nil {
			part = pJID.ToNonAD().String()
		}
	}
	ctxInfo := &waE2E.ContextInfo{
		StanzaID:    proto.String(storyMsgID),
		Participant: proto.String(part),
		RemoteJID:   proto.String(types.StatusBroadcastJID.String()),
	}
	if cached := getCachedRawMsg(storyMsgID); cached != nil {
		ctxInfo.QuotedMessage = cached
	} else if strings.TrimSpace(storyCaption) != "" {
		ctxInfo.QuotedMessage = &waE2E.Message{Conversation: proto.String(storyCaption)}
	} else {
		ctxInfo.QuotedMessage = &waE2E.Message{Conversation: proto.String("[WhatsApp Story]")}
	}
	msg := &waE2E.Message{
		ExtendedTextMessage: &waE2E.ExtendedTextMessage{
			Text:        proto.String(replyText),
			ContextInfo: ctxInfo,
		},
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	resp, err := cli.SendMessage(ctx, target, msg)
	if err != nil {
		return "", err
	}
	rememberSentMsgID(string(resp.ID))
	return string(resp.ID), nil
}

func SendPresence(chatJid string, composing bool) {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return
	}
	chat, err := types.ParseJID(chatJid)
	if err != nil {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	state := types.ChatPresencePaused
	if composing {
		state = types.ChatPresenceComposing
	}
	_ = cli.SendChatPresence(ctx, chat, state, types.ChatPresenceMediaText)
}

func SendText(chatJid, text, quoteMsgID, quoteSenderJid, quoteText, mentionJidsCSV string) (string, error) {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return "", fmt.Errorf("client not connected")
	}
	chat, err := types.ParseJID(chatJid)
	if err != nil {
		return "", fmt.Errorf("invalid chat JID: %w", err)
	}

	var mentions []string
	if strings.TrimSpace(mentionJidsCSV) != "" {
		for _, part := range strings.Split(mentionJidsCSV, ",") {
			p := strings.TrimSpace(part)
			if p != "" {
				mentions = append(mentions, p)
			}
		}
	}

	var msg *waE2E.Message
	if quoteMsgID != "" || len(mentions) > 0 {
		ctxInfo := &waE2E.ContextInfo{}
		if quoteMsgID != "" {
			ctxInfo.StanzaID = proto.String(quoteMsgID)
			cleanPart := ""
			if quoteSenderJid != "" {
				if pJID, pErr := types.ParseJID(quoteSenderJid); pErr == nil {
					cleanPart = pJID.ToNonAD().String()
				}
			}
			if cleanPart == "" {
				cleanPart = chat.ToNonAD().String()
			}
			ctxInfo.Participant = proto.String(cleanPart)
			if chat.Server != types.HiddenUserServer {
				ctxInfo.RemoteJID = proto.String(chat.ToNonAD().String())
			}
			if cached := getCachedRawMsg(quoteMsgID); cached != nil {
				ctxInfo.QuotedMessage = cached
			} else if strings.TrimSpace(quoteText) != "" {
				ctxInfo.QuotedMessage = &waE2E.Message{Conversation: proto.String(quoteText)}
			} else {
				ctxInfo.QuotedMessage = &waE2E.Message{Conversation: proto.String(" ")}
			}
		}
		if len(mentions) > 0 {
			ctxInfo.MentionedJID = mentions
		}
		msg = &waE2E.Message{
			ExtendedTextMessage: &waE2E.ExtendedTextMessage{
				Text:        proto.String(text),
				ContextInfo: ctxInfo,
			},
		}
	} else {
		msg = &waE2E.Message{
			Conversation: proto.String(text),
		}
	}

	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	resp, err := cli.SendMessage(ctx, chat, msg)
	if err != nil {
		return "", err
	}
	rememberSentMsgID(string(resp.ID))
	return string(resp.ID), nil
}

func SendAudioFile(chatJid string, filePath string, mimeType string, seconds int32, ptt bool) (string, error) {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return "", fmt.Errorf("client not connected")
	}
	chat, err := types.ParseJID(chatJid)
	if err != nil {
		return "", fmt.Errorf("invalid chat JID: %w", err)
	}
	audioBytes, err := os.ReadFile(filePath)
	if err != nil {
		return "", fmt.Errorf("audio read failed: %w", err)
	}
	if len(audioBytes) == 0 || len(audioBytes) > 8*1024*1024 {
		return "", fmt.Errorf("invalid audio size (%d bytes)", len(audioBytes))
	}
	finalMime := strings.TrimSpace(mimeType)
	if finalMime == "" {
		finalMime = "audio/ogg; codecs=opus"
	}
	secVal := uint32(1)
	if seconds > 0 {
		secVal = uint32(seconds)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
	defer cancel()
	up, err := cli.Upload(ctx, audioBytes, whatsmeow.MediaAudio)
	if err != nil {
		return "", fmt.Errorf("audio upload failed: %w", err)
	}
	msg := &waE2E.Message{
		AudioMessage: &waE2E.AudioMessage{
			URL:           proto.String(up.URL),
			DirectPath:    proto.String(up.DirectPath),
			MediaKey:      up.MediaKey,
			FileEncSHA256: up.FileEncSHA256,
			FileSHA256:    up.FileSHA256,
			FileLength:    proto.Uint64(up.FileLength),
			Mimetype:      proto.String(finalMime),
			Seconds:       proto.Uint32(secVal),
			PTT:           proto.Bool(ptt),
		},
	}
	resp, err := cli.SendMessage(ctx, chat, msg)
	if err != nil {
		return "", err
	}
	rememberSentMsgID(string(resp.ID))
	return string(resp.ID), nil
}

func SendReaction(chatJid string, senderJid string, msgID string, emoji string) error {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return fmt.Errorf("client not connected")
	}
	chat, err := types.ParseJID(chatJid)
	if err != nil {
		return fmt.Errorf("invalid chat JID: %w", err)
	}
	sender := types.EmptyJID
	if senderJid != "" {
		if parsed, err := types.ParseJID(senderJid); err == nil {
			sender = parsed
		}
	}
	reactionMsg := cli.BuildReaction(chat, sender, types.MessageID(msgID), emoji)
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	resp, err := cli.SendMessage(ctx, chat, reactionMsg)
	if err != nil {
		return err
	}
	rememberSentMsgID(string(resp.ID))
	return nil
}

func DeleteMessage(chatJid string, senderJid string, msgID string) error {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return fmt.Errorf("client not connected")
	}
	chat, err := types.ParseJID(chatJid)
	if err != nil {
		return fmt.Errorf("invalid chat JID: %w", err)
	}
	sender := types.EmptyJID
	if senderJid != "" {
		if parsed, err := types.ParseJID(senderJid); err == nil {
			sender = parsed.ToNonAD()
		}
	}
	ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
	defer cancel()

	var selfID types.JID
	var selfLID types.JID
	if cli.Store != nil && cli.Store.ID != nil {
		selfID = cli.Store.ID.ToNonAD()
		selfLID = cli.Store.LID.ToNonAD()
		if selfLID.IsEmpty() && cli.Store.LIDs != nil {
			if lid, lErr := cli.Store.LIDs.GetLIDForPN(ctx, selfID); lErr == nil && !lid.IsEmpty() {
				selfLID = lid.ToNonAD()
			}
		}
	}

	isOwnMsg := sender.IsEmpty() ||
		(!selfID.IsEmpty() && sender.User == selfID.User) ||
		(!selfLID.IsEmpty() && sender.User == selfLID.User)

	if chat.Server == types.GroupServer {
		if gInfo, gErr := cli.GetGroupInfo(ctx, chat); gErr == nil && gInfo != nil {
			botIsAdmin := false
			resolvedParticipant := sender
			for _, p := range gInfo.Participants {
				pNonAD := p.JID.ToNonAD()
				pPhone := p.PhoneNumber.ToNonAD()
				pLID := p.LID.ToNonAD()
				if (!selfID.IsEmpty() && (pNonAD.User == selfID.User || pPhone.User == selfID.User)) ||
					(!selfLID.IsEmpty() && (pNonAD.User == selfLID.User || pLID.User == selfLID.User)) {
					if p.IsAdmin || p.IsSuperAdmin {
						botIsAdmin = true
					}
				}
				if !sender.IsEmpty() &&
					((pNonAD.User != "" && pNonAD.User == sender.User) ||
						(pPhone.User != "" && pPhone.User == sender.User) ||
						(pLID.User != "" && pLID.User == sender.User)) {
					if gInfo.AddressingMode == types.AddressingModeLID {
						if !pLID.IsEmpty() {
							resolvedParticipant = pLID
						} else if pNonAD.Server == types.HiddenUserServer {
							resolvedParticipant = pNonAD
						}
					} else {
						if !pPhone.IsEmpty() {
							resolvedParticipant = pPhone
						} else if pNonAD.Server == types.DefaultUserServer {
							resolvedParticipant = pNonAD
						}
					}
				}
			}
			if !isOwnMsg && !botIsAdmin {
				return fmt.Errorf("bot is not Group Admin (make bot Group Admin to delete members' messages)")
			}
			if isOwnMsg {
				sender = types.EmptyJID
			} else {
				sender = resolvedParticipant
			}
		} else if isOwnMsg {
			sender = types.EmptyJID
		}
	} else if isOwnMsg {
		sender = types.EmptyJID
	}

	revokeMsg := cli.BuildRevoke(chat, sender, types.MessageID(msgID))
	resp, err := cli.SendMessage(ctx, chat, revokeMsg)
	if err != nil {
		return err
	}
	rememberSentMsgID(string(resp.ID))
	return nil
}

func updateGroupParticipant(groupJid string, memberJid string, action whatsmeow.ParticipantChange) error {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return fmt.Errorf("client not connected")
	}
	grp, err := types.ParseJID(groupJid)
	if err != nil {
		return fmt.Errorf("invalid group JID: %w", err)
	}
	mem, err := types.ParseJID(memberJid)
	if err != nil {
		return fmt.Errorf("invalid member JID: %w", err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	_, err = cli.UpdateGroupParticipants(ctx, grp, []types.JID{mem}, action)
	return err
}

func KickGroupMember(groupJid string, memberJid string) error {
	return updateGroupParticipant(groupJid, memberJid, whatsmeow.ParticipantChangeRemove)
}

func AddGroupMember(groupJid string, memberJid string) error {
	return updateGroupParticipant(groupJid, memberJid, whatsmeow.ParticipantChangeAdd)
}

func PromoteGroupMember(groupJid string, memberJid string) error {
	return updateGroupParticipant(groupJid, memberJid, whatsmeow.ParticipantChangePromote)
}

func DemoteGroupMember(groupJid string, memberJid string) error {
	return updateGroupParticipant(groupJid, memberJid, whatsmeow.ParticipantChangeDemote)
}

func SetGroupAnnounce(groupJid string, adminOnly bool) error {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return fmt.Errorf("client not connected")
	}
	grp, err := types.ParseJID(groupJid)
	if err != nil {
		return fmt.Errorf("invalid group JID: %w", err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	return cli.SetGroupAnnounce(ctx, grp, adminOnly)
}

func SetGroupLocked(groupJid string, locked bool) error {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return fmt.Errorf("client not connected")
	}
	grp, err := types.ParseJID(groupJid)
	if err != nil {
		return fmt.Errorf("invalid group JID: %w", err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	return cli.SetGroupLocked(ctx, grp, locked)
}

func SetGroupName(groupJid string, name string) error {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return fmt.Errorf("client not connected")
	}
	grp, err := types.ParseJID(groupJid)
	if err != nil {
		return fmt.Errorf("invalid group JID: %w", err)
	}
	cleanName := strings.TrimSpace(name)
	if cleanName == "" {
		return fmt.Errorf("group name cannot be empty")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	return cli.SetGroupName(ctx, grp, cleanName)
}

func SetGroupDescription(groupJid string, description string) error {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return fmt.Errorf("client not connected")
	}
	grp, err := types.ParseJID(groupJid)
	if err != nil {
		return fmt.Errorf("invalid group JID: %w", err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	return cli.SetGroupTopic(ctx, grp, "", "", strings.TrimSpace(description))
}

func GetGroupInviteLink(groupJid string, reset bool) (string, error) {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return "", fmt.Errorf("client not connected")
	}
	grp, err := types.ParseJID(groupJid)
	if err != nil {
		return "", fmt.Errorf("invalid group JID: %w", err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	return cli.GetGroupInviteLink(ctx, grp, reset)
}

func LeaveGroup(groupJid string) error {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return fmt.Errorf("client not connected")
	}
	grp, err := types.ParseJID(groupJid)
	if err != nil {
		return fmt.Errorf("invalid group JID: %w", err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	return cli.LeaveGroup(ctx, grp)
}

func GetGroupParticipantsCSV(groupJid string) string {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil || !cli.IsConnected() {
		return ""
	}
	grp, err := types.ParseJID(groupJid)
	if err != nil {
		return ""
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	gInfo, err := cli.GetGroupInfo(ctx, grp)
	if err != nil || gInfo == nil {
		return ""
	}
	var selfUser string
	var selfLidUser string
	if cli.Store != nil && cli.Store.ID != nil {
		selfUser = cli.Store.ID.User
		selfLidUser = cli.Store.LID.User
	}
	out := make([]string, 0, len(gInfo.Participants))
	for _, p := range gInfo.Participants {
		j := p.JID.ToNonAD()
		if j.IsEmpty() {
			continue
		}
		if j.User == selfUser || (selfLidUser != "" && j.User == selfLidUser) {
			continue
		}
		out = append(out, j.String())
	}
	return strings.Join(out, ",")
}

func GetJoinedGroupsJSON() string {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil || !cli.IsConnected() {
		return "[]"
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	groups, err := cli.GetJoinedGroups(ctx)
	if err != nil || len(groups) == 0 {
		return "[]"
	}
	out := make([]groupSummary, 0, len(groups))
	for _, g := range groups {
		if g == nil {
			continue
		}
		out = append(out, groupSummary{
			JID:              g.JID.String(),
			Name:             g.GroupName.Name,
			ParticipantCount: len(g.Participants),
		})
	}
	raw, err := json.Marshal(out)
	if err != nil {
		return "[]"
	}
	return string(raw)
}

func ResolveCanonicalJID(rawJid string) string {
	clean := strings.TrimSpace(rawJid)
	if clean == "" {
		return ""
	}
	parsed, err := types.ParseJID(clean)
	if err != nil {
		return clean
	}
	parsed = parsed.ToNonAD()
	if parsed.Server == types.DefaultUserServer {
		return parsed.String()
	}
	mu.Lock()
	cli := client
	mu.Unlock()
	if parsed.Server == types.HiddenUserServer && cli != nil && cli.Store != nil && cli.Store.LIDs != nil {
		ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
		defer cancel()
		if pn, err := cli.Store.LIDs.GetPNForLID(ctx, parsed); err == nil && !pn.IsEmpty() {
			return pn.ToNonAD().String()
		}
	}
	return parsed.String()
}

func GetAllContactsJSON() string {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil || cli.Store == nil || cli.Store.Contacts == nil {
		return "[]"
	}
	ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
	defer cancel()
	all, err := cli.Store.Contacts.GetAllContacts(ctx)
	if err != nil || len(all) == 0 {
		return "[]"
	}
	out := make([]contactSummary, 0, len(all))
	for j, info := range all {
		nonAD := j.ToNonAD()
		canon := nonAD
		if nonAD.Server == types.HiddenUserServer && cli.Store.LIDs != nil {
			if pn, err := cli.Store.LIDs.GetPNForLID(ctx, nonAD); err == nil && !pn.IsEmpty() {
				canon = pn.ToNonAD()
			}
		}
		if canon.Server != types.DefaultUserServer && canon.Server != types.HiddenUserServer {
			continue
		}
		bestName := strings.TrimSpace(info.FullName)
		if bestName == "" {
			bestName = strings.TrimSpace(info.FirstName)
		}
		if bestName == "" {
			bestName = strings.TrimSpace(info.BusinessName)
		}
		if bestName == "" {
			bestName = strings.TrimSpace(info.PushName)
		}
		phone := ""
		if canon.Server == types.DefaultUserServer {
			phone = canon.User
		}
		out = append(out, contactSummary{
			JID:      canon.String(),
			Phone:    phone,
			Name:     bestName,
			PushName: strings.TrimSpace(info.PushName),
		})
	}
	raw, err := json.Marshal(out)
	if err != nil {
		return "[]"
	}
	return string(raw)
}

func refreshSubscribedChannelsCache(ctx context.Context, cli *whatsmeow.Client) []channelSummary {
	if cli == nil {
		return nil
	}
	list, err := cli.GetSubscribedNewsletters(ctx)
	if err != nil || len(list) == 0 {
		return nil
	}
	out := make([]channelSummary, 0, len(list))
	mu.Lock()
	for _, nl := range list {
		if nl == nil {
			continue
		}
		jidStr := nl.ID.ToNonAD().String()
		name := strings.TrimSpace(nl.ThreadMeta.Name.Text)
		if name == "" {
			name = nl.ID.User
		}
		if jidStr != "" && name != "" {
			channelNames[jidStr] = name
		}
		out = append(out, channelSummary{
			JID:             jidStr,
			Name:            name,
			SubscriberCount: nl.ThreadMeta.SubscriberCount,
			Description:     strings.TrimSpace(nl.ThreadMeta.Description.Text),
		})
	}
	mu.Unlock()
	return out
}

func GetSubscribedChannelsJSON() string {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return "[]"
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	list := refreshSubscribedChannelsCache(ctx, cli)
	if len(list) == 0 {
		return "[]"
	}
	raw, err := json.Marshal(list)
	if err != nil {
		return "[]"
	}
	return string(raw)
}

func FetchRecentChannelPostsJSON(perChannel int32) string {
	mu.Lock()
	cli := client
	mu.Unlock()
	if cli == nil {
		return `{"channels":[],"posts":[]}`
	}
	limit := int(perChannel)
	if limit <= 0 {
		limit = 5
	} else if limit > 15 {
		limit = 15
	}
	ctx, cancel := context.WithTimeout(context.Background(), 18*time.Second)
	defer cancel()
	channels := refreshSubscribedChannelsCache(ctx, cli)
	posts := make([]channelPostSummary, 0, 48)
	maxCh := len(channels)
	if maxCh > 15 {
		maxCh = 15
	}
	for i := 0; i < maxCh; i++ {
		ch := channels[i]
		parsedJID, err := types.ParseJID(ch.JID)
		if err != nil {
			continue
		}
		msgs, err := cli.GetNewsletterMessages(ctx, parsedJID, &whatsmeow.GetNewsletterMessagesParams{Count: limit})
		if err != nil || len(msgs) == 0 {
			continue
		}
		for _, m := range msgs {
			if m == nil {
				continue
			}
			msgID := string(m.MessageID)
			if msgID == "" {
				msgID = fmt.Sprintf("srv_%d", m.MessageServerID)
			}
			text, matchedURL, mediaKind, _, _ := extractTextAndMedia(m.Message)
			if mediaKind == "reaction" {
				continue
			}
			cleanText := strings.TrimSpace(text)
			if matchedURL != "" && !strings.Contains(cleanText, matchedURL) {
				cleanText = strings.TrimSpace(cleanText + " " + matchedURL)
			}
			if cleanText == "" {
				switch mediaKind {
				case "image":
					cleanText = "[Channel Photo]"
				case "video", "gif":
					cleanText = "[Channel Video]"
				case "audio":
					cleanText = "[Channel Audio]"
				case "document":
					cleanText = "[Channel Document]"
				case "sticker":
					cleanText = "[Channel Sticker]"
				}
			}
			if cleanText == "" {
				continue
			}
			tsMs := m.Timestamp.UnixMilli()
			if tsMs <= 0 {
				tsMs = time.Now().UnixMilli()
			}
			posts = append(posts, channelPostSummary{
				ChannelJid:  ch.JID,
				ChannelName: ch.Name,
				MsgID:       msgID,
				Text:        cleanText,
				MediaKind:   mediaKind,
				TimestampMs: tsMs,
				ViewsCount:  m.ViewsCount,
			})
		}
	}
	resp := struct {
		Channels []channelSummary     `json:"channels"`
		Posts    []channelPostSummary `json:"posts"`
	}{
		Channels: channels,
		Posts:    posts,
	}
	raw, err := json.Marshal(resp)
	if err != nil {
		return `{"channels":[],"posts":[]}`
	}
	return string(raw)
}

