// Generated from wire/contract.json by `UNICHAT_CONTRACT=write cargo test -p unichat-contract`: don't edit.

#[allow(unused_imports)]
use super::*;

/// `app.unichat.api.SignIns$Input`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SignInsInput {
    #[serde(rename = "TEXT")]
    Text,
    #[serde(rename = "PASSWORD")]
    Password,
    #[serde(rename = "PHONE")]
    Phone,
    #[serde(rename = "CODE")]
    Code,
    #[serde(rename = "EMAIL")]
    Email,
    #[serde(rename = "CHOICE")]
    Choice,
    #[serde(rename = "LONG_TEXT")]
    LongText,
}

/// `app.unichat.api.SignIns$Look`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SignInsLook {
    #[serde(rename = "PRIMARY")]
    Primary,
    #[serde(rename = "SECONDARY")]
    Secondary,
    #[serde(rename = "LINK")]
    Link,
    #[serde(rename = "CARD")]
    Card,
    #[serde(rename = "FILE")]
    File,
}

/// `app.unichat.api.SignIns$Qr`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SignInsQr {
    pub rows: Vec<String>,
    pub size: i64,
}

/// `app.unichat.api.SignIns$Screen`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SignInsScreen {
    #[serde(rename = "NONE")]
    None,
    #[serde(rename = "PICKER")]
    Picker,
    #[serde(rename = "TELEGRAM_KEYS")]
    TelegramKeys,
    #[serde(rename = "WORKING")]
    Working,
    #[serde(rename = "FLOWS")]
    Flows,
    #[serde(rename = "STEP")]
    Step,
    #[serde(rename = "COOKIES")]
    Cookies,
    #[serde(rename = "DISCORD")]
    Discord,
    #[serde(rename = "BOT_CHAT")]
    BotChat,
    #[serde(rename = "DONE")]
    Done,
    #[serde(rename = "FAILED")]
    Failed,
}

/// `app.unichat.api.SignIns$Seen`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SignInsSeen {
    pub cookies: Vec<SignInsSiteCookie>,
    pub location: String,
    pub script: Option<String>,
}

/// `app.unichat.api.SignIns$Shown`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SignInsShown {
    pub a11y: String,
    pub copy: String,
    pub kind: SignInsShownKind,
    pub note: String,
    pub picture: Option<String>,
    pub qr: Option<SignInsQr>,
    pub text: String,
}

/// `app.unichat.api.SignIns$Shown$Kind`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SignInsShownKind {
    #[serde(rename = "QR")]
    Qr,
    #[serde(rename = "CODE")]
    Code,
    #[serde(rename = "EMOJI")]
    Emoji,
}

/// `app.unichat.api.SignIns$SiteCookie`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SignInsSiteCookie {
    pub domain: String,
    pub name: String,
    pub value: String,
}

/// `app.unichat.api.SignIns$View`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SignInsView {
    pub back: Option<String>,
    pub busy: bool,
    pub choices: Vec<SignInsChoice>,
    pub embed: Option<SignInsEmbed>,
    pub fields: Vec<SignInsField>,
    pub heading: String,
    pub keys: Option<SettingsPagesGroup>,
    pub lines: Vec<String>,
    pub note: String,
    pub problem: String,
    #[serde(rename = "problemField")]
    pub problem_field: Option<String>,
    pub screen: SignInsScreen,
    pub shown: Option<SignInsShown>,
    pub status: String,
    pub step: String,
    pub submit: String,
    pub title: String,
}

/// `app.unichat.model.StickerPack`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct StickerPack {
    pub stickers: Vec<MediaLibraryItem>,
    pub title: String,
    pub url: String,
}

/// `app.unichat.model.StickerPack$Ref`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct StickerPackRef {
    pub title: String,
    pub url: String,
}

/// `app.unichat.model.TextFormat`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum TextFormat {
    #[serde(rename = "BOLD")]
    Bold,
    #[serde(rename = "ITALIC")]
    Italic,
    #[serde(rename = "UNDERLINE")]
    Underline,
    #[serde(rename = "STRIKE")]
    Strike,
    #[serde(rename = "CODE")]
    Code,
    #[serde(rename = "SPOILER")]
    Spoiler,
    #[serde(rename = "CODE_BLOCK")]
    CodeBlock,
    #[serde(rename = "QUOTE")]
    Quote,
}

/// `app.unichat.api.Timeline$Act`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum TimelineAct {
    #[serde(rename = "VIEW")]
    View,
    #[serde(rename = "ENLARGE")]
    Enlarge,
    #[serde(rename = "GO_TO_REPLIED")]
    GoToReplied,
    #[serde(rename = "OPEN_LINK")]
    OpenLink,
    #[serde(rename = "SAVE_LINK")]
    SaveLink,
    #[serde(rename = "REPLY")]
    Reply,
    #[serde(rename = "REPLY_WITH_AI")]
    ReplyWithAi,
    #[serde(rename = "COPY")]
    Copy,
    #[serde(rename = "FORWARD")]
    Forward,
    #[serde(rename = "OPEN_FILE")]
    OpenFile,
    #[serde(rename = "SAVE_AS")]
    SaveAs,
    #[serde(rename = "TRANSCRIBE")]
    Transcribe,
    #[serde(rename = "COPY_TRANSCRIPT")]
    CopyTranscript,
    #[serde(rename = "FAVORITE")]
    Favorite,
    #[serde(rename = "SHOW_SET")]
    ShowSet,
    #[serde(rename = "PIN")]
    Pin,
    #[serde(rename = "UNPIN")]
    Unpin,
    #[serde(rename = "EDIT")]
    Edit,
    #[serde(rename = "FIX")]
    Fix,
    #[serde(rename = "SAVED_TEXT")]
    SavedText,
    #[serde(rename = "CAPTURE")]
    Capture,
    #[serde(rename = "REACT")]
    React,
    #[serde(rename = "DELETE_FOR_ALL")]
    DeleteForAll,
    #[serde(rename = "DELETE_SEVERAL")]
    DeleteSeveral,
}

/// `app.unichat.api.Timeline$Asking`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineAsking {
    pub fixing: bool,
}

/// `app.unichat.api.Timeline$Content`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineContent {
    pub blocks: bool,
    pub card: Option<String>,
    pub links: Vec<String>,
    #[serde(rename = "ownMedia")]
    pub own_media: bool,
    pub players: bool,
    pub shape: TimelineShape,
    pub words: Vec<MessageTreePart>,
}

/// `app.unichat.api.Timeline$DayRow`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineDayRow {
    pub day: String,
    pub label: String,
}

/// `app.unichat.api.Timeline$Header`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineHeader {
    #[serde(rename = "serverA11y")]
    pub server_a11y: String,
    #[serde(rename = "serverId")]
    pub server_id: Option<String>,
    #[serde(rename = "serverLink")]
    pub server_link: String,
    pub shared: String,
    pub subtitle: String,
    pub title: String,
}

/// `app.unichat.api.Timeline$Hover`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineHover {
    pub more: bool,
    pub quick: Vec<String>,
    pub react: bool,
    pub reply: bool,
}

/// `app.unichat.api.Timeline$KeptHeaderRow`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineKeptHeaderRow {
    pub a11y: String,
    pub count: i64,
    pub hint: String,
    pub title: String,
}

/// `app.unichat.api.Timeline$KeptRow`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineKeptRow {
    pub a11y: String,
    pub computer: String,
    pub first: bool,
    pub heading: String,
    pub id: String,
    pub last: bool,
    pub mine: bool,
    pub text: String,
    pub time: String,
}

/// `app.unichat.api.Timeline$Look`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineLook {
    pub avatar: bool,
    #[serde(rename = "avatarColumn")]
    pub avatar_column: bool,
    pub buttons: Vec<String>,
    pub edited: String,
    pub reply: Option<TimelineReply>,
    #[serde(rename = "senderColor")]
    pub sender_color: String,
    #[serde(rename = "showSender")]
    pub show_sender: bool,
    pub time: String,
}

/// `app.unichat.api.Timeline$MessageItem`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineMessageItem {
    pub act: TimelineAct,
    pub danger: bool,
    pub id: String,
    pub label: String,
    #[serde(rename = "separatorBefore")]
    pub separator_before: bool,
    pub value: String,
}

/// `app.unichat.api.Timeline$MessageRow`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineMessageRow {
    pub content: TimelineContent,
    pub first: bool,
    pub last: bool,
    pub look: TimelineLook,
    pub message: Message,
    pub revision: i64,
}

/// `app.unichat.api.Timeline$OlderView`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineOlderView {
    pub label: String,
    pub loading: bool,
    pub shown: bool,
}

/// `app.unichat.api.Timeline$PickEnd`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelinePickEnd {
    pub label: String,
    pub remove: String,
    pub start: bool,
}

/// `app.unichat.api.Timeline$PickFor`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum TimelinePickFor {
    #[serde(rename = "FORWARD")]
    Forward,
    #[serde(rename = "DELETE")]
    Delete,
    #[serde(rename = "CAPTURE")]
    Capture,
}

/// `app.unichat.api.Timeline$Picking`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelinePicking {
    pub count: String,
    pub end: Option<String>,
    pub ends: Vec<TimelinePickEnd>,
    pub go: String,
    #[serde(rename = "goEnabled")]
    pub go_enabled: bool,
    pub on: bool,
    pub picked: Vec<String>,
    pub purpose: TimelinePickFor,
    pub refusal: String,
    pub start: Option<String>,
}

/// `app.unichat.api.Timeline$Pill`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelinePill {
    pub a11y: String,
    pub count: i64,
    #[serde(rename = "countText")]
    pub count_text: String,
    pub mine: bool,
    pub reaction: String,
    pub who: String,
}

/// `app.unichat.api.Timeline$PinsView`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelinePinsView {
    pub count: String,
    #[serde(rename = "goA11y")]
    pub go_a11y: String,
    pub preview: String,
    pub title: String,
    pub unpin: String,
}

/// `app.unichat.api.Timeline$Quoted`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum TimelineQuoted {
    #[serde(rename = "LOADED")]
    Loaded,
    #[serde(rename = "FETCHED")]
    Fetched,
    #[serde(rename = "LOADING")]
    Loading,
    #[serde(rename = "NOT_LOADED")]
    NotLoaded,
}

/// `app.unichat.api.Timeline$Reply`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineReply {
    pub a11y: String,
    #[serde(rename = "messageId")]
    pub message_id: String,
    pub state: TimelineQuoted,
    pub text: String,
    pub who: String,
}

/// `app.unichat.api.Timeline$Row`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
#[serde(tag = "@type")]
#[allow(clippy::large_enum_variant)]
pub enum TimelineRow {
    #[serde(rename = "app.unichat.api.Timeline$DayRow")]
    DayRow(TimelineDayRow),
    #[serde(rename = "app.unichat.api.Timeline$KeptHeaderRow")]
    KeptHeaderRow(TimelineKeptHeaderRow),
    #[serde(rename = "app.unichat.api.Timeline$KeptRow")]
    KeptRow(TimelineKeptRow),
    #[serde(rename = "app.unichat.api.Timeline$MessageRow")]
    MessageRow(TimelineMessageRow),
}

/// `app.unichat.api.Timeline$Shape`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum TimelineShape {
    #[serde(rename = "DELETED")]
    Deleted,
    #[serde(rename = "PICTURE")]
    Picture,
    #[serde(rename = "INLINE_VIDEO")]
    InlineVideo,
    #[serde(rename = "AUDIO")]
    Audio,
    #[serde(rename = "FILE")]
    File,
    #[serde(rename = "JUMBO")]
    Jumbo,
    #[serde(rename = "WORDS")]
    Words,
}

/// `app.unichat.api.Timeline$SharedItem`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineSharedItem {
    pub detail: String,
    #[serde(rename = "messageId")]
    pub message_id: String,
    pub title: String,
    pub url: String,
}

/// `app.unichat.api.Timeline$SharedView`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineSharedView {
    pub shelves: Vec<TimelineShelf>,
}

/// `app.unichat.api.Timeline$Shelf`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TimelineShelf {
    pub count: i64,
    pub items: Vec<TimelineSharedItem>,
    pub kind: TimelineShelfKind,
    pub label: String,
}

/// `app.unichat.api.Timeline$ShelfKind`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum TimelineShelfKind {
    #[serde(rename = "PHOTOS")]
    Photos,
    #[serde(rename = "VIDEOS")]
    Videos,
    #[serde(rename = "AUDIOS")]
    Audios,
    #[serde(rename = "LINKS")]
    Links,
    #[serde(rename = "FILES")]
    Files,
}

/// `app.unichat.api.Transcript`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
#[serde(tag = "@type")]
#[allow(clippy::large_enum_variant)]
pub enum Transcript {
    #[serde(rename = "app.unichat.api.Transcript$Done")]
    Done(TranscriptDone),
    #[serde(rename = "app.unichat.api.Transcript$Failed")]
    Failed(TranscriptFailed),
    #[serde(rename = "app.unichat.api.Transcript$Working")]
    Working(TranscriptWorking),
}

/// `app.unichat.api.Transcript$Done`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TranscriptDone {
    pub text: String,
}

/// `app.unichat.api.Transcript$Failed`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TranscriptFailed {
    pub error: String,
}
