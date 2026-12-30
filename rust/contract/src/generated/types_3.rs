// Generated from wire/contract.json by `UNICHAT_CONTRACT=write cargo test -p unichat-contract`: don't edit.

#[allow(unused_imports)]
use super::*;

/// `app.unichat.api.MenuItem$Check`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum MenuItemCheck {
    #[serde(rename = "NONE")]
    None,
    #[serde(rename = "ON")]
    On,
    #[serde(rename = "OFF")]
    Off,
}

/// `app.unichat.model.Message`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct Message {
    pub body: String,
    pub buttons: Vec<String>,
    #[serde(rename = "chatId")]
    pub chat_id: String,
    pub deleted: bool,
    pub edited: bool,
    #[serde(rename = "externalUrl")]
    pub external_url: Option<String>,
    #[serde(rename = "fileName")]
    pub file_name: Option<String>,
    #[serde(rename = "fileSize")]
    pub file_size: i64,
    pub height: i64,
    #[serde(rename = "htmlText")]
    pub html_text: Option<String>,
    pub id: String,
    #[serde(rename = "linkPreviews")]
    pub link_previews: Vec<LinkPreview>,
    #[serde(rename = "mediaInfo")]
    pub media_info: Option<serde_json::Value>,
    #[serde(rename = "mediaUrl")]
    pub media_url: Option<String>,
    #[serde(rename = "mimeType")]
    pub mime_type: Option<String>,
    pub outgoing: bool,
    #[serde(rename = "reactionNames")]
    pub reaction_names: std::collections::BTreeMap<String, String>,
    pub reactions: std::collections::BTreeMap<String, Vec<String>>,
    #[serde(rename = "replyToId")]
    pub reply_to_id: Option<String>,
    #[serde(rename = "sendNote")]
    pub send_note: Option<String>,
    #[serde(rename = "senderId")]
    pub sender_id: String,
    #[serde(rename = "senderName")]
    pub sender_name: Option<String>,
    pub status: MessageStatus,
    pub timestamp: String,
    pub r#type: MessageType,
    #[serde(rename = "voiceWaveform")]
    pub voice_waveform: Option<Vec<i64>>,
    pub width: i64,
}

/// `app.unichat.api.MessageBox$BoxView`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageBoxBoxView {
    pub a11y: String,
    pub attach: Vec<MessageBoxWay>,
    #[serde(rename = "bannerText")]
    pub banner_text: String,
    #[serde(rename = "bannerTitle")]
    pub banner_title: String,
    #[serde(rename = "chatId")]
    pub chat_id: Option<String>,
    pub formats: Vec<MessageBoxFormat>,
    pub help: String,
    #[serde(rename = "micWhenEmpty")]
    pub mic_when_empty: bool,
    pub mode: MessageBoxMode,
    pub placeholder: String,
    pub recording: bool,
    pub statuses: Vec<MessageBoxStatus>,
}

/// `app.unichat.api.MessageBox$Format`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageBoxFormat {
    pub combo: String,
    pub id: String,
    pub label: String,
}

/// `app.unichat.api.MessageBox$FormatEdit`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageBoxFormatEdit {
    pub from: i64,
    pub text: String,
    pub to: i64,
}

/// `app.unichat.api.MessageBox$Level`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageBoxLevel {
    pub help: String,
    pub id: String,
    pub label: String,
}

/// `app.unichat.api.MessageBox$Mode`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum MessageBoxMode {
    #[serde(rename = "NONE")]
    None,
    #[serde(rename = "REPLY")]
    Reply,
    #[serde(rename = "EDIT")]
    Edit,
}

/// `app.unichat.api.MessageBox$ProtectSheet`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageBoxProtectSheet {
    pub cancel: String,
    pub choose: String,
    pub chosen: String,
    pub download: String,
    pub extensions: Vec<String>,
    #[serde(rename = "filterLabel")]
    pub filter_label: String,
    pub intro: String,
    pub levels: Vec<MessageBoxLevel>,
    pub refusal: String,
    pub title: String,
}

/// `app.unichat.api.MessageBox$Status`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageBoxStatus {
    pub id: String,
    pub text: String,
}

/// `app.unichat.api.MessageBox$Voice`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageBoxVoice {
    #[serde(rename = "anySound")]
    pub any_sound: bool,
    pub level: f64,
    pub ms: i64,
    pub recording: bool,
}

/// `app.unichat.api.MessageBox$Way`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageBoxWay {
    pub extensions: Vec<String>,
    #[serde(rename = "filterLabel")]
    pub filter_label: String,
    pub icon: String,
    pub id: String,
    pub label: String,
    pub many: bool,
    pub sheet: bool,
    pub title: String,
}

/// `app.unichat.model.MessageStatus`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum MessageStatus {
    #[serde(rename = "SENDING")]
    Sending,
    #[serde(rename = "SENT")]
    Sent,
    #[serde(rename = "DELIVERED")]
    Delivered,
    #[serde(rename = "READ")]
    Read,
    #[serde(rename = "FAILED")]
    Failed,
}

/// `app.unichat.api.MessageTree$Block`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeBlock {
    pub color: Option<String>,
    pub kind: MessageTreeBlockKind,
    pub parts: Vec<MessageTreePart>,
}

/// `app.unichat.api.MessageTree$BlockKind`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum MessageTreeBlockKind {
    #[serde(rename = "PARAGRAPH")]
    Paragraph,
    #[serde(rename = "PRE")]
    Pre,
    #[serde(rename = "QUOTE")]
    Quote,
}

/// `app.unichat.api.MessageTree$Bullets`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeBullets {
    pub items: Vec<MessageTreeItem>,
    pub numbered: bool,
}

/// `app.unichat.api.MessageTree$Cell`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeCell {
    pub head: bool,
    pub parts: Vec<MessageTreePart>,
}

/// `app.unichat.api.MessageTree$Item`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeItem {
    pub parts: Vec<MessageTreePart>,
}

/// `app.unichat.api.MessageTree$Link`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeLink {
    pub label: String,
    pub url: String,
}

/// `app.unichat.api.MessageTree$Part`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
#[serde(tag = "@type")]
#[allow(clippy::large_enum_variant)]
pub enum MessageTreePart {
    #[serde(rename = "app.unichat.api.MessageTree$Block")]
    Block(MessageTreeBlock),
    #[serde(rename = "app.unichat.api.MessageTree$Bullets")]
    Bullets(MessageTreeBullets),
    #[serde(rename = "app.unichat.api.MessageTree$Link")]
    Link(MessageTreeLink),
    #[serde(rename = "app.unichat.api.MessageTree$Picture")]
    Picture(MessageTreePicture),
    #[serde(rename = "app.unichat.api.MessageTree$Rule")]
    Rule(MessageTreeRule),
    #[serde(rename = "app.unichat.api.MessageTree$Spoiler")]
    Spoiler(MessageTreeSpoiler),
    #[serde(rename = "app.unichat.api.MessageTree$Table")]
    Table(MessageTreeTable),
    #[serde(rename = "app.unichat.api.MessageTree$Text")]
    Text(MessageTreeText),
}

/// `app.unichat.api.MessageTree$Picture`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreePicture {
    pub alt: String,
    pub height: f64,
    pub inline: bool,
    pub ratio: f64,
    pub url: String,
}

/// `app.unichat.api.MessageTree$Row`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeRow {
    pub cells: Vec<MessageTreeCell>,
}

/// `app.unichat.api.MessageTree$Rule`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeRule {
}

/// `app.unichat.api.MessageTree$Spoiler`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeSpoiler {
    pub hidden: Vec<MessageTreePart>,
    pub veil: String,
}

/// `app.unichat.api.MessageTree$Style`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeStyle {
    pub bold: bool,
    pub code: bool,
    pub color: Option<String>,
    pub italic: bool,
    pub scale: f64,
    pub strike: bool,
    pub underline: bool,
}

/// `app.unichat.api.MessageTree$Table`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeTable {
    pub rows: Vec<MessageTreeRow>,
}

/// `app.unichat.api.MessageTree$Text`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MessageTreeText {
    pub style: MessageTreeStyle,
    pub text: String,
}

/// `app.unichat.model.MessageType`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum MessageType {
    #[serde(rename = "TEXT")]
    Text,
    #[serde(rename = "EMOTE")]
    Emote,
    #[serde(rename = "NOTICE")]
    Notice,
    #[serde(rename = "IMAGE")]
    Image,
    #[serde(rename = "VIDEO")]
    Video,
    #[serde(rename = "AUDIO")]
    Audio,
    #[serde(rename = "FILE")]
    File,
    #[serde(rename = "STICKER")]
    Sticker,
    #[serde(rename = "SYSTEM")]
    System,
}

/// `app.unichat.model.Network`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum Network {
    #[serde(rename = "WHATSAPP")]
    Whatsapp,
    #[serde(rename = "TELEGRAM")]
    Telegram,
    #[serde(rename = "SIGNAL")]
    Signal,
    #[serde(rename = "INSTAGRAM")]
    Instagram,
    #[serde(rename = "MESSENGER")]
    Messenger,
    #[serde(rename = "DISCORD")]
    Discord,
    #[serde(rename = "SLACK")]
    Slack,
    #[serde(rename = "GOOGLE_MESSAGES")]
    GoogleMessages,
    #[serde(rename = "X")]
    X,
    #[serde(rename = "LINKEDIN")]
    Linkedin,
    #[serde(rename = "MATRIX")]
    Matrix,
}

/// `app.unichat.api.NewChat$ContactRow`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct NewChatContactRow {
    pub a11y: String,
    pub detail: String,
    pub id: String,
    pub name: String,
    pub picture: ChatListPicture,
}

/// `app.unichat.api.NewChat$NewChatView`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct NewChatNewChatView {
    pub accounts: Vec<ChatListChoice>,
    pub busy: bool,
    pub networks: Vec<ChatListChoice>,
    pub rows: Vec<NewChatContactRow>,
    #[serde(rename = "searchA11y")]
    pub search_a11y: String,
    pub searchable: bool,
    pub status: Option<String>,
}

/// `app.unichat.service.OlderChats$Answer`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
#[serde(tag = "@type")]
#[allow(clippy::large_enum_variant)]
pub enum OlderChatsAnswer {
    #[serde(rename = "app.unichat.service.OlderChats$Answer$Loaded")]
    Loaded(OlderChatsAnswerLoaded),
    #[serde(rename = "app.unichat.service.OlderChats$Answer$NotPossible")]
    NotPossible(OlderChatsAnswerNotPossible),
    #[serde(rename = "app.unichat.service.OlderChats$Answer$NothingMore")]
    NothingMore(OlderChatsAnswerNothingMore),
}

/// `app.unichat.service.OlderChats$Answer$Loaded`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct OlderChatsAnswerLoaded {
    pub chats: i64,
}

/// `app.unichat.service.OlderChats$Answer$NotPossible`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct OlderChatsAnswerNotPossible {
    pub reason: String,
}

/// `app.unichat.service.OlderChats$Answer$NothingMore`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct OlderChatsAnswerNothingMore {
}

/// `app.unichat.service.OlderChats$Loading`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct OlderChatsLoading {
    pub answers: std::collections::BTreeMap<String, OlderChatsAnswer>,
    pub done: i64,
    pub network: Network,
    #[serde(rename = "newChats")]
    pub new_chats: i64,
    pub stage: OlderChatsStage,
    pub total: i64,
}

/// `app.unichat.service.OlderChats$Plan`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct OlderChatsPlan {
    pub chats: i64,
    pub network: Network,
    #[serde(rename = "reconnectsServers")]
    pub reconnects_servers: bool,
    pub restarts: bool,
    pub risky: bool,
    #[serde(rename = "waitFirst")]
    pub wait_first: Option<String>,
}

/// `app.unichat.service.OlderChats$Stage`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum OlderChatsStage {
    #[serde(rename = "RESTARTING")]
    Restarting,
    #[serde(rename = "ASKING")]
    Asking,
    #[serde(rename = "ARRIVING")]
    Arriving,
    #[serde(rename = "DONE")]
    Done,
}

/// `app.unichat.api.Picks$Act`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum PicksAct {
    #[serde(rename = "USE")]
    Use,
    #[serde(rename = "ENLARGE")]
    Enlarge,
    #[serde(rename = "SHOW_SET")]
    ShowSet,
    #[serde(rename = "FAVORITE")]
    Favorite,
    #[serde(rename = "REMOVE_RECENT")]
    RemoveRecent,
}

/// `app.unichat.api.Picks$Emoji`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksEmoji {
    pub a11y: String,
    pub glyph: String,
}

/// `app.unichat.api.Picks$EmojiMode`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum PicksEmojiMode {
    #[serde(rename = "PANEL")]
    Panel,
    #[serde(rename = "REACTIONS")]
    Reactions,
    #[serde(rename = "PLAIN")]
    Plain,
}
