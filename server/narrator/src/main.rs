#![windows_subsystem = "windows"]
use rustls::{
    ServerConfig, ServerConnection, StreamOwned,
    pki_types::{CertificateDer, PrivateKeyDer, pem::PemObject},
};
use std::{
    io::{BufRead, BufReader, Read, Write},
    net::{IpAddr, TcpListener, TcpStream},
    os::windows::process::CommandExt,
    process::{Child, Command, Stdio},
    sync::{Arc, Mutex},
    time::Duration,
};
type Result<T> = std::result::Result<T, Box<dyn std::error::Error>>;

struct Engine(Child);
impl Drop for Engine {
    fn drop(&mut self) {
        let _ = self.0.kill();
        let _ = self.0.wait();
    }
}

fn peer(s: &mut TcpStream) -> Result<IpAddr> {
    let mut h = [0u8; 16];
    s.read_exact(&mut h)?;
    if &h[..12] != b"\r\n\r\n\0\r\nQUIT\n" || h[12] != 0x21 {
        return Err("proxy".into());
    }
    let len = u16::from_be_bytes([h[14], h[15]]) as usize;
    let mut b = [0u8; 512];
    if len > b.len() {
        return Err("size".into());
    }
    s.read_exact(&mut b[..len])?;
    match h[13] {
        0x11 if len >= 12 => Ok(IpAddr::from(<[u8; 4]>::try_from(&b[..4])?)),
        0x21 if len >= 36 => Ok(IpAddr::from(<[u8; 16]>::try_from(&b[..16])?)),
        _ => Err("address".into()),
    }
}

fn serve(
    mut s: TcpStream,
    config: Arc<ServerConfig>,
    allowed: Arc<Vec<IpAddr>>,
    gate: Arc<Mutex<()>>,
) -> Result<()> {
    s.set_read_timeout(Some(Duration::from_secs(8)))?;
    s.set_write_timeout(Some(Duration::from_secs(20)))?;
    if !allowed.contains(&peer(&mut s)?) {
        return Err("denied".into());
    }
    let mut stream = StreamOwned::new(ServerConnection::new(config)?, s);
    let mut engine = None;
    let mut reader = None;
    let mut guard = None;
    loop {
        let mut size = [0; 4];
        stream.read_exact(&mut size)?;
        let n = u32::from_be_bytes(size) as usize;
        if n == 0 || n > 8192 {
            break;
        }
        let mut buf = vec![0; n];
        stream.read_exact(&mut buf)?;
        let v: serde_json::Value = serde_json::from_slice(&buf)?;
        let text = v["text"].as_str().ok_or("text")?;
        let speaker = v["speaker"].as_str().ok_or("speaker")?;
        let style = v["style"].as_str().ok_or("style")?;
        if text.trim().is_empty()
            || text.chars().count() > 500
            || style.chars().count() > 320
            || ![
                "Ryan", "Vivian", "Aiden", "Serena", "Dylan", "Eric", "Sohee", "Ono_Anna",
                "Uncle_Fu",
            ]
            .contains(&speaker)
        {
            break;
        }
        if engine.is_none() {
            if let Ok(lock) = gate.try_lock() {
                guard = Some(lock)
            } else {
                stream.write_all(&0u32.to_be_bytes())?;
                break;
            }
            let mut child = Engine(
                Command::new("venv/Scripts/python.exe")
                    .args(["-u", "worker.py"])
                    .creation_flags(0x08000000)
                    .stdin(Stdio::piped())
                    .stdout(Stdio::piped())
                    .stderr(Stdio::null())
                    .spawn()?,
            );
            reader = Some(BufReader::new(child.0.stdout.take().ok_or("output")?));
            engine = Some(child);
        }
        let input = engine.as_mut().unwrap().0.stdin.as_mut().ok_or("input")?;
        writeln!(
            input,
            "{}",
            serde_json::json!({"speaker":speaker,"text":text,"style":style})
        )?;
        let mut line = Vec::new();
        reader
            .as_mut()
            .unwrap()
            .by_ref()
            .take(8_000_000)
            .read_until(b'\n', &mut line)?;
        if !line.ends_with(b"\n") {
            break;
        }
        stream.write_all(&(line.len() as u32).to_be_bytes())?;
        stream.write_all(&line)?;
        stream.flush()?;
        stream
            .sock
            .set_read_timeout(Some(Duration::from_secs(60)))?;
    }
    drop(engine);
    drop(guard);
    Ok(())
}

fn main() -> Result<()> {
    std::env::set_current_dir(std::env::current_exe()?.parent().ok_or("dir")?)?;
    let allowed = Arc::new(
        std::fs::read_to_string("allowed.txt")?
            .lines()
            .map(str::parse)
            .collect::<std::result::Result<Vec<IpAddr>, _>>()?,
    );
    let config = Arc::new(
        ServerConfig::builder()
            .with_no_client_auth()
            .with_single_cert(
                vec![CertificateDer::from_pem_file("server.pem")?],
                PrivateKeyDer::from_pem_file("server.key")?,
            )?,
    );
    let gate = Arc::new(Mutex::new(()));
    let listener = TcpListener::bind("127.0.0.1:18444")?;
    for socket in listener.incoming().flatten() {
        if Arc::strong_count(&allowed) > 6 {
            continue;
        }
        let (tls, acl, lock) = (config.clone(), allowed.clone(), gate.clone());
        std::thread::spawn(move || {
            let _ = serve(socket, tls, acl, lock);
        });
    }
    Ok(())
}
