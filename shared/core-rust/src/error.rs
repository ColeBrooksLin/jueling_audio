use thiserror::Error;

/// Unified error type exposed across FFI and internal modules.
#[derive(Debug, Error, uniffi::Error)]
pub enum CoreError {
    #[error("IO error: {msg}")]
    Io { msg: String },
    #[error("Storage error: {msg}")]
    Storage { msg: String },
    #[error("Protocol error: {msg}")]
    Protocol { msg: String },
    #[error("Invalid state: {msg}")]
    InvalidState { msg: String },
}

impl From<std::io::Error> for CoreError {
    fn from(e: std::io::Error) -> Self {
        Self::Io { msg: e.to_string() }
    }
}

impl From<rusqlite::Error> for CoreError {
    fn from(e: rusqlite::Error) -> Self {
        Self::Storage { msg: e.to_string() }
    }
}
