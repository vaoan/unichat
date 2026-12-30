//! The window protocol's contract as Rust, for the Rust core and any Rust window: its version, every served role's
//! methods ([`METHODS`]) and every record, enum and family of `$defs` as a type with serde's names. All of it is
//! generated from `src/main/resources/app/unichat/wire/contract.json` into `src/generated/`, committed, and checked
//! against the contract by `cargo test` (as `ContractTest` checks Java's). After the contract changes, write it anew
//! with `UNICHAT_CONTRACT=write cargo test -p unichat-contract`.

// Written by the generator as it is: rustfmt leaves it so, and the test compares it byte for byte.
#[rustfmt::skip]
mod generated;

pub use generated::*;

/// One overload of a served role's method: its role, its name, and its parameters' Java types as the contract lists
/// them (what a call's `types` names when a method has several overloads).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Method {
    pub role: &'static str,
    pub name: &'static str,
    pub types: &'static [&'static str],
}

/// The overloads of `role.name` in the contract; empty when it has none.
pub fn overloads(role: &str, name: &str) -> impl Iterator<Item = &'static Method> {
    let (role, name) = (role.to_owned(), name.to_owned());
    METHODS.iter().filter(move |m| m.role == role && m.name == name)
}

#[cfg(test)]
mod generate;

#[cfg(test)]
mod tests;
