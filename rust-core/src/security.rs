//! Security helpers: secret redaction, import validation.
//! Rules: no hardcoded keys, no insecure cert bypass (Chromium validates),
//! debug endpoints localhost-only, imported data is untrusted.

/// Redact anything that looks like a credential in a log line.
pub fn redact(line: &str) -> String {
    let mut out = String::with_capacity(line.len());
    for token in line.split(' ') {
        let lower = token.to_ascii_lowercase();
        if lower.contains("password=") || lower.contains("token=") || lower.contains("api_key=") {
            if let Some((k, _)) = token.split_once('=') {
                out.push_str(k);
                out.push_str("=*** ");
                continue;
            }
        }
        // scheme://user:pass@host
        if let Some(scheme_end) = token.find("://") {
            let rest = &token[scheme_end + 3..];
            if let Some(at) = rest.find('@') {
                let auth = &rest[..at];
                if let Some(colon) = auth.find(':') {
                    out.push_str(&token[..scheme_end + 3 + colon + 1]);
                    out.push_str("***");
                    out.push_str(&rest[at..]);
                    out.push(' ');
                    continue;
                }
            }
        }
        out.push_str(token);
        out.push(' ');
    }
    out.trim_end().to_string()
}

/// DevTools must never be exposed beyond the device.
pub fn devtools_bind_allowed(addr: &str) -> bool {
    matches!(addr, "127.0.0.1" | "::1" | "localhost")
}

/// Basic sanity gate for imported config/extension payloads.
pub fn import_size_ok(bytes: usize) -> bool {
    bytes <= 10 * 1024 * 1024 // 10 MiB
}
