package wabridge

import (
	"context"
	"encoding/json"
	"fmt"
	"strings"
	"sync"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/proto/waE2E"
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
	OnIncomingMessage(jsonPayload string)
	OnOwnerManualMessage(chatJid string, text string)
	OnLog(level string, msg string)
}

type incomingPayload struct {
	MsgID               string `json:"msgId"`
	ChatJid             string `json:"chatJid"`
	SenderJid           string `json:"senderJid"`
	RawSenderJid        string `json:"rawSenderJid"`
	SenderPhone         string `json:"senderPhone"`
	SenderName          string `json:"senderName"`
	GroupName           string `json:"groupName"`
	Text                string `json:"text"`
	MediaKind           string `json:"mediaKind"`
	IsGroup             bool   `json:"isGroup"`
	IsStory             bool   `json:"isStory"`
	IsSelfChat          bool   `json:"isSelfChat"`
	IsDirectlyAddressed bool   `json:"isDirectlyAddressed"`
	SenderIsAdmin       bool   `json:"senderIsAdmin"`
	BotIsAdmin          bool   `json:"botIsAdmin"`
	QuotedStanzaID      string `json:"quotedStanzaId"`
	QuotedSenderJid     string `json:"quotedSenderJid"`
	QuotedText          string `json:"quotedText"`
	ReactionEmoji       string `json:"reactionEmoji"`
}

type groupSummary struct {
	JID              string `json:"jid"`
	Name             string `json:"name"`
	ParticipantCount int    `json:"participantCount"`
}

var (
	mu          sync.Mutex
	client      *whatsmeow.Client
	container   *sqlstore.Container
	callback    EventCallback
	sentMsgIDs  = make(map[string]int64)
	sentMsgList []string
)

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

func extractTextAndMedia(msg *waE2E.Message) (text, mediaKind, reactionEmoji string, ctxInfo *waE2E.ContextInfo) {
	if msg == nil {
		return "", "text", "", nil
	}
	if r := msg.GetReactionMessage(); r != nil {
		return "", "reaction", r.GetText(), nil
	}
	if conv := msg.GetConversation(); conv != "" {
		return conv, "text", "", nil
	}
	if ext := msg.GetExtendedTextMessage(); ext != nil {
		return ext.GetText(), "text", "", ext.GetContextInfo()
	}
	if img := msg.GetImageMessage(); img != nil {
		return img.GetCaption(), "image", "", img.GetContextInfo()
	}
	if vid := msg.GetVideoMessage(); vid != nil {
		if vid.GetGifPlayback() {
			return vid.GetCaption(), "gif", "", vid.GetContextInfo()
		}
		return vid.GetCaption(), "video", "", vid.GetContextInfo()
	}
	if stk := msg.GetStickerMessage(); stk != nil {
		return "", "sticker", "", stk.GetContextInfo()
	}
	if aud := msg.GetAudioMessage(); aud != nil {
		return "", "audio", "", aud.GetContextInfo()
	}
	if doc := msg.GetDocumentMessage(); doc != nil {
		return doc.GetCaption(), "document", "", doc.GetContextInfo()
	}
	return "", "text", "", nil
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

func handleWhatsAppEvent(rawEvt any) {
	mu.Lock()
	cli := client
	cb := callback
	mu.Unlock()
	if cb == nil || cli == nil {
		return
	}

	switch evt := rawEvt.(type) {
	case *events.Connected:
		emitStatus("connected")
		emitLog("INFO", "WhatsApp linked and connected.")
	case *events.Disconnected:
		emitStatus("disconnected")
		emitLog("INFO", "WhatsApp socket disconnected; waiting for network.")
	case *events.LoggedOut:
		emitStatus("logged_out")
		emitLog("ERROR", "WhatsApp session logged out from primary phone.")
	case *events.Message:
		if evt.Message == nil {
			return
		}
		chat := evt.Info.Chat
		if chat.Server == "newsletter" {
			return
		}
		isStory := chat == types.StatusBroadcastJID
		if chat.Server == "broadcast" && !isStory {
			return
		}

		msgID := string(evt.Info.ID)
		if isBotSentMsgID(msgID) {
			return
		}

		text, mediaKind, reactionEmoji, ctxInfo := extractTextAndMedia(evt.Message)
		if evt.Info.IsFromMe && mediaKind == "reaction" {
			return
		}

		var selfID types.JID
		var selfLID types.JID
		if cli.Store != nil && cli.Store.ID != nil {
			selfID = cli.Store.ID.ToNonAD()
			selfLID = cli.Store.LID.ToNonAD()
		}

		isSelfChat := !evt.Info.IsGroup && !isStory && !selfID.IsEmpty() &&
			(chat.User == selfID.User || (!selfLID.IsEmpty() && chat.User == selfLID.User))

		// Owner typed manually from primary phone / WhatsApp Web -> pause AI for this external chat
		if evt.Info.IsFromMe && !isSelfChat {
			if !isStory && strings.TrimSpace(text) != "" && !strings.HasPrefix(strings.TrimSpace(text), ".") {
				cb.OnOwnerManualMessage(chat.String(), text)
			}
			return
		}

		ctx, cancel := context.WithTimeout(context.Background(), 6*time.Second)
		defer cancel()

		resolvedSender := resolveSenderPhoneJID(ctx, cli, evt.Info)
		senderPhone := ""
		if resolvedSender.Server == types.DefaultUserServer {
			senderPhone = resolvedSender.User
		}

		groupName := ""
		senderIsAdmin := false
		botIsAdmin := false
		isDirectlyAddressed := false

		if evt.Info.IsGroup {
			if gInfo, err := cli.GetGroupInfo(ctx, chat); err == nil && gInfo != nil {
				groupName = gInfo.GroupName.Name
				for _, p := range gInfo.Participants {
					pNonAD := p.JID.ToNonAD()
					pPhone := p.PhoneNumber.ToNonAD()
					pLID := p.LID.ToNonAD()
					if (!selfID.IsEmpty() && (pNonAD == selfID || pPhone == selfID)) ||
						(!selfLID.IsEmpty() && (pNonAD == selfLID || pLID == selfLID)) {
						if p.IsAdmin || p.IsSuperAdmin {
							botIsAdmin = true
						}
					}
					sNonAD := evt.Info.Sender.ToNonAD()
					if pNonAD == sNonAD || pNonAD == resolvedSender || pPhone == resolvedSender || pLID == sNonAD {
						if p.IsAdmin || p.IsSuperAdmin {
							senderIsAdmin = true
						}
					}
				}
			}
		}

		quotedStanzaID := ""
		quotedSenderJid := ""
		quotedText := ""
		if ctxInfo != nil {
			quotedStanzaID = ctxInfo.GetStanzaID()
			quotedSenderJid = ctxInfo.GetParticipant()
			if qm := ctxInfo.GetQuotedMessage(); qm != nil {
				qt, _, _, _ := extractTextAndMedia(qm)
				quotedText = qt
			}
			if !selfID.IsEmpty() {
				if quotedSenderJid != "" {
					if qJID, err := types.ParseJID(quotedSenderJid); err == nil {
						if qJID.User == selfID.User || (!selfLID.IsEmpty() && qJID.User == selfLID.User) {
							isDirectlyAddressed = true
						}
					}
				}
				for _, m := range ctxInfo.GetMentionedJID() {
					if mJID, err := types.ParseJID(m); err == nil {
						if mJID.User == selfID.User || (!selfLID.IsEmpty() && mJID.User == selfLID.User) {
							isDirectlyAddressed = true
						}
					}
				}
			}
		}

		payload := incomingPayload{
			MsgID:               msgID,
			ChatJid:             chat.String(),
			SenderJid:           resolvedSender.String(),
			RawSenderJid:        evt.Info.Sender.ToNonAD().String(),
			SenderPhone:         senderPhone,
			SenderName:          evt.Info.PushName,
			GroupName:           groupName,
			Text:                text,
			MediaKind:           mediaKind,
			IsGroup:             evt.Info.IsGroup,
			IsStory:             isStory,
			IsSelfChat:          isSelfChat,
			IsDirectlyAddressed: isDirectlyAddressed,
			SenderIsAdmin:       senderIsAdmin,
			BotIsAdmin:          botIsAdmin,
			QuotedStanzaID:      quotedStanzaID,
			QuotedSenderJid:     quotedSenderJid,
			QuotedText:          quotedText,
			ReactionEmoji:       reactionEmoji,
		}
		rawBytes, err := json.Marshal(payload)
		if err != nil {
			return
		}
		cb.OnIncomingMessage(string(rawBytes))
	}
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
			emitStatus("awaiting_pairing")
			return nil
		}
		if !connected {
			emitStatus("connecting")
			return c.Connect()
		}
		return nil
	}
	mu.Unlock()

	store.DeviceProps.Os = proto.String("WaNexus Android")
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()

	dbLog := waLog.Noop
	c, err := sqlstore.New(ctx, "sqlite", "file:"+dbPath+"?_pragma=foreign_keys(1)&_pragma=journal_mode(WAL)", dbLog)
	if err != nil {
		return fmt.Errorf("sqlstore init failed: %w", err)
	}

	deviceStore, err := c.GetFirstDevice(ctx)
	if err != nil {
		_ = c.Close()
		return fmt.Errorf("device store failed: %w", err)
	}

	cli := whatsmeow.NewClient(deviceStore, waLog.Noop)
	cli.AddEventHandler(handleWhatsAppEvent)

	mu.Lock()
	container = c
	client = cli
	mu.Unlock()

	if cli.Store.ID == nil {
		emitStatus("awaiting_pairing")
		return nil
	}

	emitStatus("connecting")
	if err := cli.Connect(); err != nil {
		return fmt.Errorf("connect failed: %w", err)
	}
	return nil
}

func Stop() {
	mu.Lock()
	cli := client
	c := container
	client = nil
	container = nil
	mu.Unlock()

	if cli != nil {
		cli.Disconnect()
	}
	if c != nil {
		_ = c.Close()
	}
	emitStatus("disconnected")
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

func RequestPairingCode(phone string) (string, error) {
	mu.Lock()
	cli := client
	cb := callback
	mu.Unlock()
	if cli == nil {
		return "", fmt.Errorf("client not started")
	}
	if cli.Store.ID != nil {
		return "", fmt.Errorf("device already paired")
	}
	digits := extractDigits(phone)
	if strings.HasPrefix(digits, "01") && len(digits) == 11 {
		digits = "88" + digits
	}
	if len(digits) < 10 {
		return "", fmt.Errorf("invalid phone number")
	}

	if !cli.IsConnected() {
		if err := cli.Connect(); err != nil {
			return "", fmt.Errorf("connect failed: %w", err)
		}
		for i := 0; i < 20 && !cli.IsConnected(); i++ {
			time.Sleep(250 * time.Millisecond)
		}
	}

	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	code, err := cli.PairPhone(ctx, digits, true, whatsmeow.PairClientChrome, "Chrome (Linux)")
	if err != nil {
		return "", fmt.Errorf("pair phone failed: %w", err)
	}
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
			sender = parsed
		}
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	_ = cli.MarkRead(ctx, []types.MessageID{types.MessageID(msgID)}, time.Now(), chat, sender)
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
			if quoteSenderJid != "" {
				ctxInfo.Participant = proto.String(quoteSenderJid)
			}
			if quoteText != "" {
				ctxInfo.QuotedMessage = &waE2E.Message{Conversation: proto.String(quoteText)}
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
			sender = parsed
		}
	}
	revokeMsg := cli.BuildRevoke(chat, sender, types.MessageID(msgID))
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	resp, err := cli.SendMessage(ctx, chat, revokeMsg)
	if err != nil {
		return err
	}
	rememberSentMsgID(string(resp.ID))
	return nil
}

func KickGroupMember(groupJid string, memberJid string) error {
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
	_, err = cli.UpdateGroupParticipants(ctx, grp, []types.JID{mem}, whatsmeow.ParticipantChangeRemove)
	return err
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
