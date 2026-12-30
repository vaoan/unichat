// Generated from wire/contract.json by `UNICHAT_CONTRACT=write cargo test -p unichat-contract`: don't edit.
//! The contract's types, its version and its served roles' methods.

/// The contract's version, `major.minor`: what a window sends in `X-Unichat-Contract`.
pub const VERSION: &str = "19.0";

mod types_1;
pub use types_1::*;
mod types_2;
pub use types_2::*;
mod types_3;
pub use types_3::*;
mod types_4;
pub use types_4::*;
mod types_5;
pub use types_5::*;
mod types_6;
pub use types_6::*;
mod methods;
pub use methods::METHODS;

#[cfg(test)]
pub(crate) mod examples;
