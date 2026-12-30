// Generated from wire/contract.json by `UNICHAT_CONTRACT=write cargo test -p unichat-contract`: don't edit.

#[allow(unused_imports)]
use super::*;

/// `app.unichat.model.Account`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct Account {
    pub detail: Option<String>,
    pub id: String,
    pub label: String,
    pub network: Network,
    pub status: AccountStatus,
}

/// `app.unichat.model.AccountStatus`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum AccountStatus {
    #[serde(rename = "CONNECTED")]
    Connected,
    #[serde(rename = "CONNECTING")]
    Connecting,
    #[serde(rename = "NEEDS_LOGIN")]
    NeedsLogin,
    #[serde(rename = "ERROR")]
    Error,
    #[serde(rename = "NOT_AVAILABLE")]
    NotAvailable,
}

/// `app.unichat.api.Appearance$Look`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct AppearanceLook {
    pub accent: String,
    #[serde(rename = "aiButtons")]
    pub ai_buttons: bool,
    #[serde(rename = "alwaysShowActions")]
    pub always_show_actions: bool,
    #[serde(rename = "compactList")]
    pub compact_list: bool,
    #[serde(rename = "highContrast")]
    pub high_contrast: PreferencesMode,
    pub language: String,
    #[serde(rename = "networkBadges")]
    pub network_badges: bool,
    #[serde(rename = "readableFont")]
    pub readable_font: bool,
    #[serde(rename = "reduceMotion")]
    pub reduce_motion: PreferencesMode,
    #[serde(rename = "showInDock")]
    pub show_in_dock: bool,
    #[serde(rename = "strongFocus")]
    pub strong_focus: bool,
    #[serde(rename = "systemHighContrast")]
    pub system_high_contrast: bool,
    #[serde(rename = "systemReducedMotion")]
    pub system_reduced_motion: bool,
    #[serde(rename = "textScale")]
    pub text_scale: f64,
    pub theme: PreferencesTheme,
    #[serde(rename = "wideSpacing")]
    pub wide_spacing: bool,
}

/// `app.unichat.service.ArchiveWaking$Step`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum ArchiveWakingStep {
    #[serde(rename = "SERVER")]
    Server,
    #[serde(rename = "CHATS")]
    Chats,
    #[serde(rename = "RETRYING")]
    Retrying,
    #[serde(rename = "DONE")]
    Done,
}

/// `app.unichat.service.ArchiveWaking$Waking`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ArchiveWakingWaking {
    pub done: i64,
    pub server: Option<String>,
    pub step: ArchiveWakingStep,
    pub total: i64,
}

/// `app.unichat.api.Bars$AccountAlert`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BarsAccountAlert {
    pub detail: String,
    pub fix: String,
    #[serde(rename = "fixA11y")]
    pub fix_a11y: String,
    pub line: String,
    pub network: Network,
}

/// `app.unichat.api.Bars$Banner`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BarsBanner {
    pub error: bool,
    pub text: String,
}

/// `app.unichat.api.Bars$TaskAction`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BarsTaskAction {
    pub a11y: String,
    pub enabled: bool,
    pub id: String,
    pub label: String,
}

/// `app.unichat.api.Bars$TaskLine`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BarsTaskLine {
    pub a11y: String,
    pub actions: Vec<BarsTaskAction>,
    #[serde(rename = "chatId")]
    pub chat_id: Option<String>,
    pub count: String,
    #[serde(rename = "countDetail")]
    pub count_detail: String,
    pub detail: String,
    pub done: Option<f64>,
    pub icon: String,
    pub id: String,
    pub picture: Option<String>,
    pub stage: String,
    pub what: String,
    pub r#where: String,
    #[serde(rename = "whereA11y")]
    pub where_a11y: String,
}

/// `app.unichat.api.Bars$UpdateLine`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BarsUpdateLine {
    pub address: String,
    pub dismiss: String,
    pub download: String,
    #[serde(rename = "downloadA11y")]
    pub download_a11y: String,
    pub text: String,
}

/// `app.unichat.service.BridgeAccess$DiscordGuild`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BridgeAccessDiscordGuild {
    pub bridged: bool,
    pub id: String,
    pub name: String,
}

/// `app.unichat.api.BridgeSignIn$Account`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BridgeSignInAccount {
    pub id: String,
    pub name: Option<String>,
    pub state: Option<String>,
}

/// `app.unichat.api.BridgeSignIn$CookieField`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BridgeSignInCookieField {
    pub id: String,
    pub pattern: Option<String>,
    pub required: bool,
    pub sources: Vec<BridgeSignInSource>,
}

/// `app.unichat.api.BridgeSignIn$CookieParams`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BridgeSignInCookieParams {
    #[serde(rename = "extractJs")]
    pub extract_js: Option<String>,
    pub fields: Vec<BridgeSignInCookieField>,
    pub url: String,
    #[serde(rename = "userAgent")]
    pub user_agent: Option<String>,
    #[serde(rename = "waitForUrlPattern")]
    pub wait_for_url_pattern: Option<String>,
}

/// `app.unichat.api.BridgeSignIn$Display`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BridgeSignInDisplay {
    #[serde(rename = "canCancel")]
    pub can_cancel: bool,
    pub data: Option<String>,
    #[serde(rename = "imageUrl")]
    pub image_url: Option<String>,
    pub r#type: String,
}

/// `app.unichat.api.BridgeSignIn$Field`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BridgeSignInField {
    #[serde(rename = "defaultValue")]
    pub default_value: Option<String>,
    pub description: String,
    pub id: String,
    pub name: String,
    pub optional: bool,
    pub options: Vec<String>,
    pub pattern: Option<String>,
    pub r#type: String,
}

/// `app.unichat.api.BridgeSignIn$Flow`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BridgeSignInFlow {
    pub description: String,
    pub id: String,
    pub name: String,
}

/// `app.unichat.api.BridgeSignIn$Source`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BridgeSignInSource {
    #[serde(rename = "cookieDomain")]
    pub cookie_domain: Option<String>,
    pub name: String,
    pub r#type: String,
}

/// `app.unichat.api.BridgeSignIn$Step`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BridgeSignInStep {
    pub cookies: Option<BridgeSignInCookieParams>,
    pub display: Option<BridgeSignInDisplay>,
    pub fields: Vec<BridgeSignInField>,
    pub instructions: String,
    #[serde(rename = "loginId")]
    pub login_id: String,
    #[serde(rename = "stepId")]
    pub step_id: String,
    pub r#type: String,
    #[serde(rename = "userLoginId")]
    pub user_login_id: Option<String>,
}

/// `app.unichat.model.Chat`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct Chat {
    #[serde(rename = "accountId")]
    pub account_id: Option<String>,
    pub archived: bool,
    #[serde(rename = "avatarUrl")]
    pub avatar_url: Option<String>,
    #[serde(rename = "bridgeBot")]
    pub bridge_bot: bool,
    pub favorite: bool,
    pub features: RoomFeatures,
    pub group: bool,
    pub id: String,
    pub invite: bool,
    #[serde(rename = "lastActivity")]
    pub last_activity: String,
    #[serde(rename = "lastOutgoing")]
    pub last_outgoing: bool,
    #[serde(rename = "lastPreview")]
    pub last_preview: String,
    #[serde(rename = "lastSenderName")]
    pub last_sender_name: Option<String>,
    #[serde(rename = "lowPriority")]
    pub low_priority: bool,
    #[serde(rename = "markedUnread")]
    pub marked_unread: bool,
    pub members: Vec<Member>,
    #[serde(rename = "mentionCount")]
    pub mention_count: i64,
    pub muted: bool,
    pub network: Network,
    #[serde(rename = "personalSpace")]
    pub personal_space: bool,
    pub pinned: bool,
    #[serde(rename = "prefKey")]
    pub pref_key: Option<String>,
    #[serde(rename = "reminderAt")]
    pub reminder_at: Option<String>,
    pub space: bool,
    #[serde(rename = "spaceChildren")]
    pub space_children: Vec<String>,
    #[serde(rename = "spaceParents")]
    pub space_parents: Vec<String>,
    #[serde(rename = "textKey")]
    pub text_key: Option<String>,
    pub title: String,
    pub topic: Option<String>,
    pub typing: Vec<String>,
    #[serde(rename = "unreadCount")]
    pub unread_count: i64,
}

/// `app.unichat.api.ChatList$AccountTag`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListAccountTag {
    pub color: String,
    pub name: String,
    #[serde(rename = "shortName")]
    pub short_name: String,
}

/// `app.unichat.api.ChatList$Action`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListAction {
    pub icon: String,
    pub item: MenuItem,
}

/// `app.unichat.api.ChatList$Badge`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListBadge {
    pub dot: bool,
    pub muted: bool,
    pub text: String,
}

/// `app.unichat.api.ChatList$ChatListView`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListChatListView {
    pub accounts: Vec<ChatListChoice>,
    pub empty: String,
    pub favorites: Vec<ChatListTile>,
    pub filters: Vec<ChatListChoice>,
    pub header: Option<ChatListHeader>,
    #[serde(rename = "offersNewChat")]
    pub offers_new_chat: bool,
    #[serde(rename = "offersRecover")]
    pub offers_recover: bool,
    pub rows: Vec<ChatListRow>,
    pub title: String,
}

/// `app.unichat.api.ChatList$Choice`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListChoice {
    pub a11y: String,
    pub id: String,
    pub label: String,
    pub on: bool,
}

/// `app.unichat.api.ChatList$Header`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListHeader {
    pub actions: Vec<MenuItem>,
    pub back: String,
    pub title: String,
}

/// `app.unichat.api.ChatList$Info`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListInfo {
    pub actions: Vec<ChatListAction>,
    pub members: Vec<ChatListPerson>,
    #[serde(rename = "membersTitle")]
    pub members_title: String,
    pub reminder: String,
    pub subtitle: String,
}

/// `app.unichat.api.ChatList$Kind`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum ChatListKind {
    #[serde(rename = "CHAT")]
    Chat,
    #[serde(rename = "SERVER")]
    Server,
    #[serde(rename = "OFFER")]
    Offer,
    #[serde(rename = "UNJOINED")]
    Unjoined,
    #[serde(rename = "FOLDER")]
    Folder,
}

/// `app.unichat.api.ChatList$Marks`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListMarks {
    pub muted: bool,
    pub pinned: bool,
    pub reminder: bool,
}

/// `app.unichat.api.ChatList$NetworkBadge`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListNetworkBadge {
    pub color: String,
    pub letter: String,
}

/// `app.unichat.api.ChatList$Person`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListPerson {
    #[serde(rename = "avatarUrl")]
    pub avatar_url: Option<String>,
    pub id: String,
    pub name: String,
    pub shown: String,
}

/// `app.unichat.api.ChatList$Picture`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListPicture {
    pub color: String,
    pub initials: String,
    pub network: Option<Network>,
    #[serde(rename = "networkBadge")]
    pub network_badge: Option<ChatListNetworkBadge>,
    pub url: Option<String>,
}

/// `app.unichat.api.ChatList$RailButton`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListRailButton {
    pub a11y: String,
    pub active: bool,
    pub badge: String,
    pub id: String,
    pub label: String,
    pub mark: ChatListRailButtonMark,
    pub network: Option<Network>,
    pub ring: f64,
    pub unread: i64,
}

/// `app.unichat.api.ChatList$RailButton$Mark`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum ChatListRailButtonMark {
    #[serde(rename = "NONE")]
    None,
    #[serde(rename = "BROKEN")]
    Broken,
    #[serde(rename = "RECOVERING")]
    Recovering,
}

/// `app.unichat.api.ChatList$RailView`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListRailView {
    #[serde(rename = "addAccount")]
    pub add_account: ChatListRailButton,
    pub below: Vec<ChatListRailButton>,
    pub networks: Vec<ChatListRailButton>,
    pub places: Vec<ChatListRailButton>,
    pub settings: ChatListRailButton,
}

/// `app.unichat.api.ChatList$Row`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListRow {
    pub a11y: String,
    pub account: Option<ChatListAccountTag>,
    pub badge: Option<ChatListBadge>,
    pub current: bool,
    pub id: String,
    pub kind: ChatListKind,
    pub marks: ChatListMarks,
    pub picture: ChatListPicture,
    pub preview: String,
    pub stamp: String,
    pub title: String,
    pub typing: bool,
    pub unread: bool,
}

/// `app.unichat.api.ChatList$Tile`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatListTile {
    pub a11y: String,
    pub current: bool,
    pub kind: ChatListKind,
    #[serde(rename = "moreA11y")]
    pub more_a11y: String,
    pub name: String,
    pub picture: ChatListPicture,
    #[serde(rename = "rowId")]
    pub row_id: String,
    pub unread: bool,
    pub whole: String,
}

/// `app.unichat.service.ChatService$ContactSupport`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatServiceContactSupport {
    pub list: bool,
    pub search: bool,
}

/// `app.unichat.service.ChatService$GroupOffer`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct ChatServiceGroupOffer {
    pub id: String,
    pub name: String,
}

/// `app.unichat.api.CloudSync$Activity`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct CloudSyncActivity {
    #[serde(rename = "bytesPerSecond")]
    pub bytes_per_second: i64,
    pub done: i64,
    pub item: Option<String>,
    pub sent: i64,
    pub size: i64,
    pub step: CloudSyncStep,
    pub total: i64,
}
