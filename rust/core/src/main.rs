//! `unichat-core --forward-to http://127.0.0.1:<port>/`: Unichat's core in Rust. It serves the window protocol
//! (`docs/PROTOCOL.md`) on the loopback address at a port of its own, and says where on its first line of output
//! (`listening http://127.0.0.1:<port>/`). What it doesn't answer itself yet (`ported::Ported`) it forwards to the Java core
//! at that address. It ends when its input does, so it never outlives what started it; with `--tally <file>` it then
//! writes there what it answered and what it forwarded (`tally`).

mod forward;
mod guard;
mod ported;
mod properties;
mod route;
mod rpc;
mod tally;
mod texts;

use forward::Upstream;
use hyper::Request;
use hyper::server::conn::http1;
use hyper::service::service_fn;
use hyper_util::rt::TokioIo;
use route::{Shared, route};
use std::convert::Infallible;
use std::process::ExitCode;
use std::sync::Arc;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;

/// The value after `flag` in `args`.
fn option<'a>(args: &'a [String], flag: &str) -> Option<&'a String> {
    args.get(args.iter().position(|a| a == flag)? + 1)
}

fn upstream_from(args: &[String]) -> Option<Upstream> {
    Upstream::parse(option(args, "--forward-to")?)
}

#[tokio::main(flavor = "multi_thread", worker_threads = 2)]
async fn main() -> ExitCode {
    let args: Vec<String> = std::env::args().collect();
    let Some(up) = upstream_from(&args) else {
        eprintln!("usage: unichat-core --forward-to http://127.0.0.1:<port>/");
        return ExitCode::from(2);
    };
    let listener = match TcpListener::bind("127.0.0.1:0").await {
        Ok(l) => l,
        Err(e) => {
            eprintln!("unichat-core: can't listen: {e}");
            return ExitCode::FAILURE;
        }
    };
    let Ok(at) = listener.local_addr() else { return ExitCode::FAILURE };
    let mut out = tokio::io::stdout();
    if out.write_all(format!("listening http://127.0.0.1:{}/\n", at.port()).as_bytes()).await.is_err()
        || out.flush().await.is_err()
    {
        return ExitCode::FAILURE;
    }
    let shared = Arc::new(Shared { up, port: at.port(), tally: tally::Tally::default() });
    tokio::select! {
        () = serve(listener, Arc::clone(&shared)) => {},
        () = input_ends() => {},
    }
    let ported: Vec<String> = ported::Ported::ALL.iter().map(|p| p.name().to_owned()).collect();
    match option(&args, "--tally") {
        Some(file) if std::fs::write(file, shared.tally.lines(&ported)).is_err() => {
            eprintln!("unichat-core: can't write the tally to {file}");
            ExitCode::FAILURE
        }
        _ => ExitCode::SUCCESS,
    }
}

/// Returns once standard input ends (what started the core closed it, or ended).
async fn input_ends() {
    let mut input = tokio::io::stdin();
    let mut buf = [0u8; 256];
    while matches!(input.read(&mut buf).await, Ok(n) if n > 0) {}
}

async fn serve(listener: TcpListener, shared: Arc<Shared>) {
    loop {
        let Ok((stream, _)) = listener.accept().await else { continue };
        let shared = Arc::clone(&shared);
        tokio::spawn(async move {
            let service = service_fn(move |req: Request<hyper::body::Incoming>| {
                let shared = Arc::clone(&shared);
                async move { Ok::<_, Infallible>(route(req, &shared).await) }
            });
            // A window that goes away mid-answer ends its connection; nothing to say about it.
            let _ = http1::Builder::new().serve_connection(TokioIo::new(stream), service).await;
        });
    }
}

#[cfg(test)]
mod tests {
    use super::upstream_from;

    #[test]
    fn the_upstream_comes_from_forward_to() {
        let args = |a: &[&str]| a.iter().map(|s| (*s).to_string()).collect::<Vec<_>>();
        assert!(upstream_from(&args(&["core", "--forward-to", "http://127.0.0.1:9/"])).is_some());
        assert!(upstream_from(&args(&["core", "--forward-to"])).is_none());
        assert!(upstream_from(&args(&["core"])).is_none());
    }

    #[test]
    fn an_option_is_the_value_after_its_flag() {
        let args: Vec<String> = ["core", "--tally", "t.txt", "--forward-to"].iter().map(|s| (*s).to_string()).collect();
        assert_eq!(super::option(&args, "--tally").map(String::as_str), Some("t.txt"));
        assert_eq!(super::option(&args, "--forward-to"), None);
        assert_eq!(super::option(&args, "--other"), None);
    }
}
