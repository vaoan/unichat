// Generated from wire/contract.json by `UNICHAT_CONTRACT=write cargo test -p unichat-contract`: don't edit.

#[allow(unused_imports)]
use super::*;

/// `app.unichat.api.CloudSync$KeyChanged`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct CloudSyncKeyChanged {
    pub code: Option<String>,
    pub dropped: Vec<String>,
    pub left: Vec<String>,
    pub refused: std::collections::BTreeMap<String, String>,
    #[serde(rename = "resealFailed")]
    pub reseal_failed: bool,
}

/// `app.unichat.api.CloudSync$Moving`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct CloudSyncMoving {
    pub at: Option<String>,
    pub files: i64,
    pub planted: Vec<String>,
    pub strays: std::collections::BTreeMap<String, String>,
}

/// `app.unichat.api.CloudSync$Notice`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct CloudSyncNotice {
    #[serde(rename = "computersDamaged")]
    pub computers_damaged: std::collections::BTreeMap<String, String>,
    pub damaged: Vec<CloudSyncPart>,
    pub replaced: Vec<CloudSyncPart>,
    #[serde(rename = "textsDamaged")]
    pub texts_damaged: std::collections::BTreeMap<String, String>,
}

/// `app.unichat.api.CloudSync$Part`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum CloudSyncPart {
    #[serde(rename = "SETTINGS")]
    Settings,
    #[serde(rename = "AI")]
    Ai,
    #[serde(rename = "SECRETS")]
    Secrets,
    #[serde(rename = "PINNED")]
    Pinned,
    #[serde(rename = "TRANSCRIPTS")]
    Transcripts,
    #[serde(rename = "SESSIONS")]
    Sessions,
}

/// `app.unichat.api.CloudSync$Status`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct CloudSyncStatus {
    pub conflicts: i64,
    pub connected: bool,
    pub error: Option<String>,
    #[serde(rename = "lastSync")]
    pub last_sync: Option<String>,
    #[serde(rename = "lastVerified")]
    pub last_verified: Option<String>,
    #[serde(rename = "mediaPaused")]
    pub media_paused: bool,
    pub moving: CloudSyncMoving,
    #[serde(rename = "nextRetry")]
    pub next_retry: Option<String>,
    pub now: Option<CloudSyncActivity>,
    pub retrying: i64,
    pub uploaded: i64,
    pub vault: CloudSyncVaultState,
    #[serde(rename = "vaultNotice")]
    pub vault_notice: Option<CloudSyncNotice>,
    pub waiting: i64,
}

/// `app.unichat.api.CloudSync$Step`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum CloudSyncStep {
    #[serde(rename = "SETTINGS")]
    Settings,
    #[serde(rename = "LEARNED")]
    Learned,
    #[serde(rename = "UPLOADING")]
    Uploading,
    #[serde(rename = "VERIFYING")]
    Verifying,
}

/// `app.unichat.api.CloudSync$VaultState`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum CloudSyncVaultState {
    #[serde(rename = "NONE")]
    None,
    #[serde(rename = "LOCKED")]
    Locked,
    #[serde(rename = "DECLINED")]
    Declined,
    #[serde(rename = "OPEN")]
    Open,
    #[serde(rename = "REMOVED")]
    Removed,
    #[serde(rename = "UNRECOGNIZED")]
    Unrecognized,
    #[serde(rename = "MISSING")]
    Missing,
}

/// `app.unichat.api.Commands$Offer`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct CommandsOffer {
    pub action: KeyAction,
    pub chat: Option<Chat>,
    pub hint: String,
    pub id: String,
    pub label: String,
}

/// `app.unichat.api.Computer`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct Computer {
    pub machine: String,
    pub name: String,
    pub seen: String,
    pub signed: Vec<ComputerSigned>,
}

/// `app.unichat.api.Computer$Signed`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ComputerSigned {
    pub account: String,
    pub network: String,
    pub working: bool,
}

/// `app.unichat.model.ConnectionState`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum ConnectionState {
    #[serde(rename = "CONNECTING")]
    Connecting,
    #[serde(rename = "SYNCING")]
    Syncing,
    #[serde(rename = "ONLINE")]
    Online,
    #[serde(rename = "OFFLINE")]
    Offline,
    #[serde(rename = "LOGGED_OUT")]
    LoggedOut,
}

/// `app.unichat.model.Contact`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct Contact {
    #[serde(rename = "dmRoomId")]
    pub dm_room_id: Option<String>,
    pub id: String,
    pub identifiers: Vec<String>,
    pub mxid: Option<String>,
    pub name: String,
}

/// `app.unichat.service.DiscordArchive$Archived`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct DiscordArchiveArchived {
    pub rooms: i64,
    pub servers: i64,
}

/// `app.unichat.service.DiscordArchive$Freed`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct DiscordArchiveFreed {
    pub failed: i64,
    pub servers: i64,
}

/// `app.unichat.api.FixMode`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum FixMode {
    #[serde(rename = "OFF")]
    Off,
    #[serde(rename = "AFTER")]
    After,
    #[serde(rename = "BEFORE")]
    Before,
}

/// `app.unichat.service.Folder`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct Folder {
    #[serde(rename = "chatKeys")]
    pub chat_keys: Vec<String>,
    pub favorite: bool,
    pub id: String,
    pub name: String,
}

/// `app.unichat.api.Forwards$ForwardSheet`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ForwardsForwardSheet {
    pub cancel: String,
    pub gifs: Option<ForwardsOption>,
    #[serde(rename = "sayLabel")]
    pub say_label: String,
    pub says: Vec<ForwardsOption>,
    pub search: String,
    pub send: String,
    pub title: String,
}

/// `app.unichat.api.Forwards$Going`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ForwardsGoing {
    pub a11y: String,
    pub count: String,
    pub detail: String,
    pub icon: String,
    pub progress: f64,
    pub shown: bool,
    pub stoppable: bool,
    pub what: String,
    pub r#where: String,
    #[serde(rename = "whereChat")]
    pub where_chat: Option<String>,
}

/// `app.unichat.api.Forwards$Option`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ForwardsOption {
    pub id: String,
    pub label: String,
    pub on: bool,
}

/// `app.unichat.api.Forwards$Question`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ForwardsQuestion {
    pub cancel: String,
    pub go: String,
    pub text: String,
    pub title: String,
}

/// `app.unichat.api.Forwards$Target`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ForwardsTarget {
    #[serde(rename = "chatId")]
    pub chat_id: String,
    #[serde(rename = "chosenA11y")]
    pub chosen_a11y: String,
    pub network: String,
    #[serde(rename = "notChosenA11y")]
    pub not_chosen_a11y: String,
    pub title: String,
}

/// `app.unichat.model.Gif`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct Gif {
    #[serde(rename = "gifUrl")]
    pub gif_url: String,
    pub height: i64,
    pub id: String,
    #[serde(rename = "mp4Url")]
    pub mp4_url: Option<String>,
    #[serde(rename = "previewUrl")]
    pub preview_url: String,
    pub provider: String,
    pub title: String,
    pub width: i64,
}

/// `app.unichat.model.KeptLine`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct KeptLine {
    pub machine: Option<String>,
    pub text: SavedText,
}

/// `app.unichat.api.KeyAction`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum KeyAction {
    #[serde(rename = "NONE")]
    None,
    #[serde(rename = "COMMAND_BAR")]
    CommandBar,
    #[serde(rename = "NEW_CHAT")]
    NewChat,
    #[serde(rename = "SETTINGS")]
    Settings,
    #[serde(rename = "FOCUS_COMPOSER")]
    FocusComposer,
    #[serde(rename = "FOCUS_SEARCH")]
    FocusSearch,
    #[serde(rename = "CLEAR_SEARCH")]
    ClearSearch,
    #[serde(rename = "CLOSE")]
    Close,
    #[serde(rename = "PREVIOUS_CHAT")]
    PreviousChat,
    #[serde(rename = "NEXT_CHAT")]
    NextChat,
    #[serde(rename = "PREVIOUS_UNREAD")]
    PreviousUnread,
    #[serde(rename = "NEXT_UNREAD")]
    NextUnread,
    #[serde(rename = "ARCHIVE")]
    Archive,
    #[serde(rename = "TOGGLE_READ")]
    ToggleRead,
    #[serde(rename = "INFO")]
    Info,
    #[serde(rename = "AI_DRAFT")]
    AiDraft,
    #[serde(rename = "AI_FIX")]
    AiFix,
    #[serde(rename = "NEXT_ZONE")]
    NextZone,
    #[serde(rename = "PREVIOUS_ZONE")]
    PreviousZone,
    #[serde(rename = "ZOOM_IN")]
    ZoomIn,
    #[serde(rename = "ZOOM_OUT")]
    ZoomOut,
    #[serde(rename = "ZOOM_RESET")]
    ZoomReset,
    #[serde(rename = "VIEW_INBOX")]
    ViewInbox,
    #[serde(rename = "VIEW_UNREAD")]
    ViewUnread,
    #[serde(rename = "VIEW_FAVORITES")]
    ViewFavorites,
    #[serde(rename = "VIEW_LOW_PRIORITY")]
    ViewLowPriority,
    #[serde(rename = "VIEW_ARCHIVED")]
    ViewArchived,
    #[serde(rename = "FOLDERS")]
    Folders,
    #[serde(rename = "ACCOUNTS")]
    Accounts,
    #[serde(rename = "ADD_ACCOUNT")]
    AddAccount,
    #[serde(rename = "LOG_OUT")]
    LogOut,
    #[serde(rename = "LOAD_OLDER")]
    LoadOlder,
    #[serde(rename = "PASTE_INTO_CHAT")]
    PasteIntoChat,
    #[serde(rename = "TYPE_INTO_COMPOSER")]
    TypeIntoComposer,
    #[serde(rename = "REPLY")]
    Reply,
    #[serde(rename = "TRANSCRIBE")]
    Transcribe,
    #[serde(rename = "EDIT")]
    Edit,
    #[serde(rename = "PLAY")]
    Play,
    #[serde(rename = "COPY")]
    Copy,
    #[serde(rename = "MESSAGE_MENU")]
    MessageMenu,
    #[serde(rename = "TO_COMPOSER")]
    ToComposer,
    #[serde(rename = "SEND")]
    Send,
    #[serde(rename = "NEW_LINE")]
    NewLine,
    #[serde(rename = "SELECT_LINE_UP")]
    SelectLineUp,
    #[serde(rename = "SELECT_LINE_DOWN")]
    SelectLineDown,
    #[serde(rename = "SELECT_TO_START")]
    SelectToStart,
    #[serde(rename = "SELECT_TO_END")]
    SelectToEnd,
    #[serde(rename = "CANCEL_MODE")]
    CancelMode,
    #[serde(rename = "EDIT_LAST")]
    EditLast,
    #[serde(rename = "BOLD")]
    Bold,
    #[serde(rename = "UNDERLINE")]
    Underline,
    #[serde(rename = "STRIKE")]
    Strike,
    #[serde(rename = "PICK")]
    Pick,
    #[serde(rename = "PICK_RANGE")]
    PickRange,
    #[serde(rename = "END_PICKING")]
    EndPicking,
    #[serde(rename = "TOWARDS_OLDER")]
    TowardsOlder,
    #[serde(rename = "CHOOSE")]
    Choose,
    #[serde(rename = "TO_LIST")]
    ToList,
    #[serde(rename = "MOVE_UP")]
    MoveUp,
    #[serde(rename = "MOVE_DOWN")]
    MoveDown,
    #[serde(rename = "MOVE_LEFT")]
    MoveLeft,
    #[serde(rename = "MOVE_RIGHT")]
    MoveRight,
    #[serde(rename = "DISCARD")]
    Discard,
    #[serde(rename = "FULL_SCREEN")]
    FullScreen,
    #[serde(rename = "PREVIOUS")]
    Previous,
    #[serde(rename = "NEXT")]
    Next,
    #[serde(rename = "FIRST")]
    First,
    #[serde(rename = "LAST")]
    Last,
    #[serde(rename = "PAN_LEFT")]
    PanLeft,
    #[serde(rename = "PAN_RIGHT")]
    PanRight,
    #[serde(rename = "PAN_UP")]
    PanUp,
    #[serde(rename = "PAN_DOWN")]
    PanDown,
    #[serde(rename = "PICTURE_BIGGER")]
    PictureBigger,
    #[serde(rename = "PICTURE_SMALLER")]
    PictureSmaller,
    #[serde(rename = "FIT")]
    Fit,
    #[serde(rename = "ACTUAL_SIZE")]
    ActualSize,
    #[serde(rename = "ROTATE")]
    Rotate,
    #[serde(rename = "PLAY_PAUSE")]
    PlayPause,
    #[serde(rename = "SEEK_BACK")]
    SeekBack,
    #[serde(rename = "SEEK_FORWARD")]
    SeekForward,
    #[serde(rename = "SKIP_BACK")]
    SkipBack,
    #[serde(rename = "SKIP_FORWARD")]
    SkipForward,
    #[serde(rename = "LOUDER")]
    Louder,
    #[serde(rename = "QUIETER")]
    Quieter,
    #[serde(rename = "MUTE")]
    Mute,
    #[serde(rename = "FASTER")]
    Faster,
    #[serde(rename = "SLOWER")]
    Slower,
    #[serde(rename = "FRAME_NEXT")]
    FrameNext,
    #[serde(rename = "FRAME_PREVIOUS")]
    FramePrevious,
    #[serde(rename = "TO_START")]
    ToStart,
    #[serde(rename = "TO_END")]
    ToEnd,
    #[serde(rename = "SEEK_0")]
    Seek0,
    #[serde(rename = "SEEK_10")]
    Seek10,
    #[serde(rename = "SEEK_20")]
    Seek20,
    #[serde(rename = "SEEK_30")]
    Seek30,
    #[serde(rename = "SEEK_40")]
    Seek40,
    #[serde(rename = "SEEK_50")]
    Seek50,
    #[serde(rename = "SEEK_60")]
    Seek60,
    #[serde(rename = "SEEK_70")]
    Seek70,
    #[serde(rename = "SEEK_80")]
    Seek80,
    #[serde(rename = "SEEK_90")]
    Seek90,
    #[serde(rename = "NEXT_WINDOW")]
    NextWindow,
    #[serde(rename = "PREVIOUS_WINDOW")]
    PreviousWindow,
    #[serde(rename = "BRING_FRONT")]
    BringFront,
}

/// `app.unichat.api.KeyBindings`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct KeyBindings {
    pub bindings: Vec<KeyBindingsBinding>,
}

/// `app.unichat.api.KeyBindings$Binding`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct KeyBindingsBinding {
    pub action: KeyAction,
    pub keys: Vec<String>,
    pub needs: Vec<KeyStateFlag>,
    pub refuses: Vec<KeyStateFlag>,
    pub zones: Vec<KeyStateZone>,
}

/// `app.unichat.api.KeyState`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct KeyState {
    pub flags: Vec<KeyStateFlag>,
    pub zone: KeyStateZone,
}

/// `app.unichat.api.KeyState$Flag`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum KeyStateFlag {
    #[serde(rename = "CHAT_OPEN")]
    ChatOpen,
    #[serde(rename = "OVERLAY_OPEN")]
    OverlayOpen,
    #[serde(rename = "HAS_TEXT")]
    HasText,
    #[serde(rename = "REPLYING")]
    Replying,
    #[serde(rename = "TYPES")]
    Types,
    #[serde(rename = "PICKING")]
    Picking,
    #[serde(rename = "ZOOMED")]
    Zoomed,
    #[serde(rename = "ON_BUTTON")]
    OnButton,
    #[serde(rename = "ON_SLIDER")]
    OnSlider,
    #[serde(rename = "LISTS_ALL")]
    ListsAll,
}

/// `app.unichat.api.KeyState$Zone`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum KeyStateZone {
    #[serde(rename = "RAIL")]
    Rail,
    #[serde(rename = "LIST")]
    List,
    #[serde(rename = "TIMELINE")]
    Timeline,
    #[serde(rename = "COMPOSER")]
    Composer,
    #[serde(rename = "PANEL")]
    Panel,
    #[serde(rename = "SEARCH")]
    Search,
    #[serde(rename = "TEXT")]
    Text,
    #[serde(rename = "OTHER")]
    Other,
    #[serde(rename = "CHOICE")]
    Choice,
    #[serde(rename = "SHEET")]
    Sheet,
    #[serde(rename = "VOICE")]
    Voice,
    #[serde(rename = "VIEWER")]
    Viewer,
    #[serde(rename = "VIDEO")]
    Video,
}

/// `app.unichat.api.Keys$Row`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct KeysRow {
    pub keys: String,
    pub what: String,
}

/// `app.unichat.model.LinkMedia`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct LinkMedia {
    pub kind: LinkMediaKind,
    #[serde(rename = "mimeType")]
    pub mime_type: Option<String>,
    pub size: i64,
    pub url: String,
}

/// `app.unichat.model.LinkMedia$Kind`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum LinkMediaKind {
    #[serde(rename = "VIDEO")]
    Video,
    #[serde(rename = "AUDIO")]
    Audio,
}

/// `app.unichat.model.LinkPreview`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct LinkPreview {
    pub description: String,
    pub gif: bool,
    pub height: i64,
    pub image: Option<String>,
    pub site: String,
    pub title: String,
    pub url: String,
    pub video: Option<LinkMedia>,
    pub width: i64,
}

/// `app.unichat.api.LoadOlderChats$OlderChatsPlan`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct LoadOlderChatsOlderChatsPlan {
    pub a11y: String,
    pub lines: Vec<String>,
    pub name: String,
    pub network: Network,
    pub risk: Option<String>,
    pub tick: Option<String>,
}

/// `app.unichat.api.LoadOlderChats$OlderChatsView`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct LoadOlderChatsOlderChatsView {
    pub cancel: String,
    pub load: String,
    pub loadable: bool,
    pub plans: Vec<LoadOlderChatsOlderChatsPlan>,
    pub title: String,
    pub traffic: String,
}

/// `app.unichat.model.MediaLibrary$Item`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MediaLibraryItem {
    pub height: i64,
    pub info: Option<serde_json::Value>,
    pub kind: MediaLibraryKind,
    pub mime: Option<String>,
    pub url: String,
    pub width: i64,
}

/// `app.unichat.model.MediaLibrary$Kind`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum MediaLibraryKind {
    #[serde(rename = "STICKER")]
    Sticker,
    #[serde(rename = "GIF")]
    Gif,
    #[serde(rename = "EMOJI")]
    Emoji,
}

/// `app.unichat.model.Member`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct Member {
    #[serde(rename = "avatarUrl")]
    pub avatar_url: Option<String>,
    pub id: String,
    pub name: Option<String>,
}

/// `app.unichat.api.MenuItem`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MenuItem {
    pub ask: Option<MenuItemAsk>,
    pub check: MenuItemCheck,
    pub danger: bool,
    pub enabled: bool,
    pub id: String,
    pub items: Vec<MenuItem>,
    pub label: String,
    #[serde(rename = "separatorBefore")]
    pub separator_before: bool,
}

/// `app.unichat.api.MenuItem$Ask`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct MenuItemAsk {
    pub cancel: String,
    pub confirm: String,
    pub danger: bool,
    pub field: Option<String>,
    pub initial: String,
    pub question: String,
}
