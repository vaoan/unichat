// Generated from wire/contract.json by `UNICHAT_CONTRACT=write cargo test -p unichat-contract`: don't edit.

#[allow(unused_imports)]
use super::*;

/// `app.unichat.api.Transcript$Working`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct TranscriptWorking {
    pub what: String,
}

/// `app.unichat.api.VaultView`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct VaultView {
    #[serde(rename = "codeUnconfirmed")]
    pub code_unconfirmed: bool,
    pub computers: Vec<VaultViewComputer>,
    pub state: CloudSyncVaultState,
    pub ways: Vec<VaultViewWay>,
}

/// `app.unichat.api.VaultView$Computer`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct VaultViewComputer {
    #[serde(rename = "firstSeen")]
    pub first_seen: Option<String>,
    pub here: bool,
    #[serde(rename = "keyChanged")]
    pub key_changed: bool,
    pub label: String,
    pub machine: String,
    #[serde(rename = "newSinceRemoval")]
    pub new_since_removal: bool,
    pub unseen: bool,
}

/// `app.unichat.api.VaultView$Way`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum VaultViewWay {
    #[serde(rename = "RECOVERY")]
    Recovery,
    #[serde(rename = "PASSWORD")]
    Password,
    #[serde(rename = "GOOGLE")]
    Google,
    #[serde(rename = "PASSKEY")]
    Passkey,
    #[serde(rename = "ACCOUNT")]
    Account,
}

/// `app.unichat.model.VoiceNote`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct VoiceNote {
    #[serde(rename = "durationMs")]
    pub duration_ms: i64,
    pub file: String,
    pub waveform: Vec<i64>,
}

/// `app.unichat.api.Welcome$Started`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct WelcomeStarted {
    #[serde(rename = "signedIn")]
    pub signed_in: bool,
}

/// `app.unichat.api.WindowState$Place`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct WindowStatePlace {
    #[serde(rename = "accountId")]
    pub account_id: Option<String>,
    #[serde(rename = "chatId")]
    pub chat_id: Option<String>,
    #[serde(rename = "folderId")]
    pub folder_id: Option<String>,
    pub network: Option<Network>,
    pub search: String,
    pub sheet: WindowStateSheet,
    #[serde(rename = "sideTab")]
    pub side_tab: String,
    #[serde(rename = "spaceId")]
    pub space_id: Option<String>,
    pub view: WindowStateView,
}

/// `app.unichat.api.WindowState$Sheet`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct WindowStateSheet {
    pub kind: WindowStateSheetKind,
    pub network: Option<Network>,
    pub page: String,
}

/// `app.unichat.api.WindowState$Sheet$Kind`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum WindowStateSheetKind {
    #[serde(rename = "NONE")]
    None,
    #[serde(rename = "NEW_CHAT")]
    NewChat,
    #[serde(rename = "OLDER_CHATS")]
    OlderChats,
    #[serde(rename = "SETTINGS")]
    Settings,
}

/// `app.unichat.api.WindowState$View`
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum WindowStateView {
    #[serde(rename = "INBOX")]
    Inbox,
    #[serde(rename = "UNREAD")]
    Unread,
    #[serde(rename = "FAVORITES")]
    Favorites,
    #[serde(rename = "LOW_PRIORITY")]
    LowPriority,
    #[serde(rename = "ARCHIVED")]
    Archived,
    #[serde(rename = "FOLDERS")]
    Folders,
}

/// `app.unichat.api.Writing$AiButton`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct WritingAiButton {
    pub busy: bool,
    pub icon: String,
    pub id: String,
    pub label: String,
}

/// `app.unichat.api.Writing$BoxText`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct WritingBoxText {
    #[serde(rename = "chatId")]
    pub chat_id: String,
    pub from: i64,
    pub rewrites: Option<String>,
    pub text: String,
    pub to: i64,
}

/// `app.unichat.api.Writing$Queued`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct WritingQueued {
    pub cancel: String,
    pub n: i64,
    #[serde(rename = "sendNow")]
    pub send_now: String,
    pub text: String,
    #[serde(rename = "wouldAnswer")]
    pub would_answer: String,
}

/// `app.unichat.api.Writing$Working`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct WritingWorking {
    pub id: String,
    pub text: String,
}

/// `app.unichat.api.Writing$WritingView`
#[derive(Clone, Debug, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct WritingWritingView {
    pub ai: Vec<WritingAiButton>,
    pub fixing: Vec<String>,
    pub queued: Vec<WritingQueued>,
    pub working: Vec<WritingWorking>,
}
