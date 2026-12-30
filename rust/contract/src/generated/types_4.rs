// Generated from wire/contract.json by `UNICHAT_CONTRACT=write cargo test -p unichat-contract`: don't edit.

#[allow(unused_imports)]
use super::*;

/// `app.unichat.api.Picks$EmojiSection`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksEmojiSection {
    pub emoji: Vec<PicksEmoji>,
    pub hint: Option<String>,
    pub id: String,
    pub title: String,
}

/// `app.unichat.api.Picks$Found`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksFound {
    pub notice: String,
    pub sets: Vec<PicksStickerSet>,
    pub stickers: Vec<PicksSticker>,
}

/// `app.unichat.api.Picks$Gifs`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksGifs {
    pub found: Vec<Gif>,
    pub notice: String,
    pub providers: bool,
    pub searching: bool,
    pub title: String,
}

/// `app.unichat.api.Picks$Group`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksGroup {
    pub emoji: Vec<String>,
    pub title: String,
}

/// `app.unichat.api.Picks$ItemChoice`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksItemChoice {
    pub act: PicksAct,
    pub label: String,
    #[serde(rename = "separatorBefore")]
    pub separator_before: bool,
    pub value: String,
}

/// `app.unichat.api.Picks$MediaTab`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksMediaTab {
    pub accepted: bool,
    pub notices: Vec<String>,
    pub sections: Vec<PicksTileSection>,
    pub sets: Vec<PicksSetSection>,
    #[serde(rename = "setsTitle")]
    pub sets_title: String,
}

/// `app.unichat.api.Picks$SetSection`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksSetSection {
    pub a11y: String,
    pub loading: bool,
    pub notice: String,
    pub open: bool,
    pub tiles: Vec<PicksTile>,
    pub title: String,
    pub url: String,
}

/// `app.unichat.api.Picks$Sticker`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksSticker {
    pub item: MediaLibraryItem,
    pub what: String,
}

/// `app.unichat.api.Picks$StickerSet`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksStickerSet {
    pub failed: bool,
    pub loaded: bool,
    pub loading: bool,
    pub stickers: Vec<PicksSticker>,
    pub title: String,
    pub url: String,
}

/// `app.unichat.api.Picks$Suggested`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksSuggested {
    pub a11y: String,
    pub emoji: String,
    pub stickers: Vec<PicksSticker>,
    pub tiles: Vec<PicksTile>,
}

/// `app.unichat.api.Picks$Tile`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksTile {
    pub a11y: String,
    pub item: MediaLibraryItem,
    pub picture: Message,
    pub preview: Option<String>,
}

/// `app.unichat.api.Picks$TileSection`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct PicksTileSection {
    pub id: String,
    pub notice: String,
    pub rebuild: bool,
    pub tiles: Vec<PicksTile>,
    pub title: String,
}

/// `app.unichat.api.Picks$Viewer`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum PicksViewer {
    #[serde(rename = "PICTURE")]
    Picture,
    #[serde(rename = "VIDEO")]
    Video,
}

/// `app.unichat.api.Preferences$Mode`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum PreferencesMode {
    #[serde(rename = "SYSTEM")]
    System,
    #[serde(rename = "ON")]
    On,
    #[serde(rename = "OFF")]
    Off,
}

/// `app.unichat.api.Preferences$ReadReceipts`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum PreferencesReadReceipts {
    #[serde(rename = "ALWAYS")]
    Always,
    #[serde(rename = "ON_REPLY")]
    OnReply,
    #[serde(rename = "NEVER")]
    Never,
}

/// `app.unichat.api.Preferences$Theme`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum PreferencesTheme {
    #[serde(rename = "SYSTEM")]
    System,
    #[serde(rename = "LIGHT")]
    Light,
    #[serde(rename = "DARK")]
    Dark,
}

/// `app.unichat.api.ReadyTone`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum ReadyTone {
    #[serde(rename = "CHIME")]
    Chime,
    #[serde(rename = "SOFT")]
    Soft,
    #[serde(rename = "BELL")]
    Bell,
    #[serde(rename = "OFF")]
    Off,
}

/// `app.unichat.model.RoomFeatures`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct RoomFeatures {
    #[serde(rename = "allowedReactions")]
    pub allowed_reactions: Option<Vec<String>>,
    #[serde(rename = "anyFile")]
    pub any_file: bool,
    pub delete: i64,
    #[serde(rename = "deleteForMe")]
    pub delete_for_me: bool,
    #[serde(rename = "deleteMaxAgeSec")]
    pub delete_max_age_sec: i64,
    pub edit: i64,
    #[serde(rename = "editMaxAgeSec")]
    pub edit_max_age_sec: i64,
    pub files: std::collections::BTreeMap<String, i64>,
    pub formats: Vec<TextFormat>,
    pub mimes: std::collections::BTreeMap<String, Vec<String>>,
    pub reaction: i64,
    #[serde(rename = "reactionCount")]
    pub reaction_count: i64,
    pub reply: i64,
    pub unrestricted: bool,
}

/// `app.unichat.model.SaveKind`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SaveKind {
    #[serde(rename = "PHOTOS")]
    Photos,
    #[serde(rename = "VIDEOS")]
    Videos,
    #[serde(rename = "AUDIO")]
    Audio,
    #[serde(rename = "DOCUMENTS")]
    Documents,
    #[serde(rename = "GIFS")]
    Gifs,
    #[serde(rename = "LINKS")]
    Links,
    #[serde(rename = "TEXTS")]
    Texts,
}

/// `app.unichat.model.SavedText`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SavedText {
    pub at: String,
    #[serde(rename = "chatId")]
    pub chat_id: String,
    pub from: String,
    #[serde(rename = "fromId")]
    pub from_id: String,
    pub id: String,
    pub mine: bool,
    pub seen: String,
    pub text: String,
    pub written: bool,
}

/// `app.unichat.service.Saving$Doing`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SavingDoing {
    #[serde(rename = "LOOKING")]
    Looking,
    #[serde(rename = "DOWNLOADING")]
    Downloading,
    #[serde(rename = "ASKING_OLDER")]
    AskingOlder,
    #[serde(rename = "STOPPING")]
    Stopping,
}

/// `app.unichat.service.Saving$Exploring`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SavingExploring {
    pub back: Option<String>,
    pub looked: i64,
    pub now: Option<SavingNow>,
    pub running: bool,
    pub saved: i64,
    pub start: bool,
    pub unavailable: i64,
}

/// `app.unichat.service.Saving$Now`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SavingNow {
    pub at: Option<String>,
    pub doing: SavingDoing,
    pub done: f64,
    pub what: Option<String>,
}

/// `app.unichat.service.Saving$Version`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SavingVersion {
    pub meta: String,
    pub text: String,
}

/// `app.unichat.service.SendAs`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SendAs {
    #[serde(rename = "AS_IS")]
    AsIs,
    #[serde(rename = "PHOTO")]
    Photo,
    #[serde(rename = "DOCUMENT")]
    Document,
    #[serde(rename = "MOVING")]
    Moving,
}

/// `app.unichat.api.SettingsPages$Group`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SettingsPagesGroup {
    pub help: String,
    pub items: Vec<SettingsPagesItem>,
    pub section: bool,
    pub title: String,
}

/// `app.unichat.api.SettingsPages$Item`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SettingsPagesItem {
    pub a11y: String,
    pub detail: String,
    pub enabled: bool,
    pub help: String,
    pub id: String,
    pub kind: SettingsPagesKind,
    pub label: String,
    pub options: Vec<SettingsPagesOption>,
    pub range: SettingsPagesRange,
    pub tone: SettingsPagesTone,
    pub value: String,
}

/// `app.unichat.api.SettingsPages$Kind`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SettingsPagesKind {
    #[serde(rename = "TEXT")]
    Text,
    #[serde(rename = "KEYS")]
    Keys,
    #[serde(rename = "AVATAR")]
    Avatar,
    #[serde(rename = "TOGGLE")]
    Toggle,
    #[serde(rename = "CHOICE")]
    Choice,
    #[serde(rename = "SLIDER")]
    Slider,
    #[serde(rename = "FIELD")]
    Field,
    #[serde(rename = "SECRET")]
    Secret,
    #[serde(rename = "AREA")]
    Area,
    #[serde(rename = "BUTTON")]
    Button,
    #[serde(rename = "MENU")]
    Menu,
    #[serde(rename = "LINK")]
    Link,
    #[serde(rename = "PROGRESS")]
    Progress,
    #[serde(rename = "CODE")]
    Code,
    #[serde(rename = "FOLDER")]
    Folder,
}

/// `app.unichat.api.SettingsPages$Nav`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SettingsPagesNav {
    pub current: bool,
    pub id: String,
    pub title: String,
}

/// `app.unichat.api.SettingsPages$Option`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SettingsPagesOption {
    pub a11y: String,
    pub color: String,
    pub id: String,
    pub label: String,
}

/// `app.unichat.api.SettingsPages$Page`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SettingsPagesPage {
    pub back: String,
    pub groups: Vec<SettingsPagesGroup>,
    pub id: String,
    pub title: String,
}

/// `app.unichat.api.SettingsPages$Range`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SettingsPagesRange {
    pub max: f64,
    pub min: f64,
    pub step: f64,
}

/// `app.unichat.api.SettingsPages$Tone`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SettingsPagesTone {
    #[serde(rename = "PLAIN")]
    Plain,
    #[serde(rename = "HELP")]
    Help,
    #[serde(rename = "OK")]
    Ok,
    #[serde(rename = "WARNING")]
    Warning,
    #[serde(rename = "ERROR")]
    Error,
    #[serde(rename = "PRIMARY")]
    Primary,
    #[serde(rename = "DANGER")]
    Danger,
}

/// `app.unichat.support.SharedSession`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SharedSession {
    pub account: String,
    pub at: String,
    pub bridge: String,
    pub fields: std::collections::BTreeMap<String, String>,
    pub gone: bool,
}

/// `app.unichat.service.SignInOutcome`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SignInOutcome {
    pub account: String,
    pub name: Option<String>,
    pub network: Network,
    pub state: SignInOutcomeState,
    pub why: Option<String>,
}

/// `app.unichat.service.SignInOutcome$State`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SignInOutcomeState {
    #[serde(rename = "SIGNING_IN")]
    SigningIn,
    #[serde(rename = "SIGNED_IN")]
    SignedIn,
    #[serde(rename = "FAILED")]
    Failed,
    #[serde(rename = "NEEDS_PIN")]
    NeedsPin,
}

/// `app.unichat.api.SignIns$Choice`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SignInsChoice {
    pub a11y: String,
    pub badge: String,
    pub chat: String,
    pub detail: String,
    pub enabled: bool,
    pub id: String,
    pub look: SignInsLook,
    pub more: bool,
    pub title: String,
}

/// `app.unichat.api.SignIns$Embed`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SignInsEmbed {
    pub asked: i64,
    #[serde(rename = "everyMs")]
    pub every_ms: i64,
    pub mode: SignInsEmbedMode,
    pub network: Network,
    pub params: Option<BridgeSignInCookieParams>,
    pub script: String,
    pub url: String,
    #[serde(rename = "userAgent")]
    pub user_agent: String,
}

/// `app.unichat.api.SignIns$Embed$Mode`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum SignInsEmbedMode {
    #[serde(rename = "COOKIES")]
    Cookies,
    #[serde(rename = "CAPTURE")]
    Capture,
    #[serde(rename = "TOKEN")]
    Token,
}

/// `app.unichat.api.SignIns$Field`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct SignInsField {
    pub help: String,
    pub id: String,
    pub initial: String,
    pub input: SignInsInput,
    pub label: String,
    pub options: Vec<String>,
    pub placeholder: String,
}
