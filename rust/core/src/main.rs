//! `unichat-core --forward-to http://127.0.0.1:<port>/`: Unichat's core in Rust. It serves the window protocol
//! (`docs/PROTOCOL.md`) on the loopback address at a port of its own, and says where on its first line of output
//! (`listening http://127.0.0.1:<port>/`). What it doesn't answer itself yet it forwards to the Java core at that
//! address. It ends when its input does, so it never outlives what started it.

mod forward;
mod guard;

use forward::{Upstream, forward, plain};
use hyper::server::conn::http1;
use hyper::service::service_fn;
use hyper::{Request, StatusCode};
use hyper_util::rt::TokioIo;
use std::convert::Infallible;
use std::process::ExitCode;
use std::sync::Arc;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;

fn upstream_from(args: &[String]) -> Option<Upstream> {
    let at = args.iter().position(|a| a == "--forward-to")?;
    Upstream::parse(args.get(at + 1)?)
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
    tokio::select! {
        () = serve(listener, Arc::new(up), at.port()) => ExitCode::SUCCESS,
        () = input_ends() => ExitCode::SUCCESS,
    }
}

/// Returns once standard input ends (what started the core closed it, or ended).
async fn input_ends() {
    let mut input = tokio::io::stdin();
    let mut buf = [0u8; 256];
    while matches!(input.read(&mut buf).await, Ok(n) if n > 0) {}
}

async fn serve(listener: TcpListener, up: Arc<Upstream>, port: u16) {
    loop {
        let Ok((stream, _)) = listener.accept().await else { continue };
        let up = Arc::clone(&up);
        tokio::spawn(async move {
            let service = service_fn(move |req: Request<hyper::body::Incoming>| {
                let up = Arc::clone(&up);
                async move {
                    if !guard::ours(req.headers(), port) {
                        return Ok::<_, Infallible>(plain(StatusCode::FORBIDDEN));
                    }
                    Ok(forward(req, &up).await)
                }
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
}
