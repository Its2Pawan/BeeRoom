//! Bookmarks: folder tree, search, Netscape HTML + JSON import/export.
//! Netscape format is the de-facto interchange format every browser
//! (Chrome, Firefox, Safari) imports/exports, so it is the primary one.

use crate::json_escape;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BookmarkNode {
    pub id: u64,
    pub title: String,
    /// `None` = folder, `Some(url)` = bookmark.
    pub url: Option<String>,
    pub created_at: i64,
    pub children: Vec<BookmarkNode>,
}

impl BookmarkNode {
    pub fn is_folder(&self) -> bool {
        self.url.is_none()
    }
}

#[derive(Debug, Clone)]
pub struct BookmarkTree {
    root: BookmarkNode,
    next_id: u64,
}

impl Default for BookmarkTree {
    fn default() -> Self {
        Self::new()
    }
}

impl BookmarkTree {
    pub fn new() -> Self {
        Self {
            root: BookmarkNode {
                id: 0,
                title: "Bookmarks".into(),
                url: None,
                created_at: 0,
                children: Vec::new(),
            },
            next_id: 1,
        }
    }

    pub fn root(&self) -> &BookmarkNode {
        &self.root
    }

    fn alloc(&mut self) -> u64 {
        let id = self.next_id;
        self.next_id += 1;
        id
    }

    fn find_mut(node: &mut BookmarkNode, id: u64) -> Option<&mut BookmarkNode> {
        if node.id == id {
            return Some(node);
        }
        node.children.iter_mut().find_map(|c| Self::find_mut(c, id))
    }

    fn find_ref(node: &BookmarkNode, id: u64) -> Option<&BookmarkNode> {
        if node.id == id {
            return Some(node);
        }
        node.children.iter().find_map(|c| Self::find_ref(c, id))
    }

    pub fn find(&self, id: u64) -> Option<&BookmarkNode> {
        Self::find_ref(&self.root, id)
    }

    /// Add a folder under `parent_id` (0 = root). Returns new id.
    pub fn add_folder(&mut self, parent_id: u64, title: &str, created_at: i64) -> Option<u64> {
        let id = self.alloc();
        let parent = Self::find_mut(&mut self.root, parent_id)?;
        if !parent.is_folder() {
            return None;
        }
        parent.children.push(BookmarkNode {
            id,
            title: title.to_string(),
            url: None,
            created_at,
            children: Vec::new(),
        });
        Some(id)
    }

    /// Add a bookmark under `parent_id` (0 = root). Returns new id.
    /// Duplicate URL in the same folder returns the existing id.
    pub fn add_bookmark(
        &mut self,
        parent_id: u64,
        title: &str,
        url: &str,
        created_at: i64,
    ) -> Option<u64> {
        if let Some(parent) = Self::find_ref(&self.root, parent_id) {
            if let Some(existing) = parent.children.iter().find(|c| c.url.as_deref() == Some(url)) {
                return Some(existing.id);
            }
        }
        let id = self.alloc();
        let parent = Self::find_mut(&mut self.root, parent_id)?;
        if !parent.is_folder() {
            return None;
        }
        parent.children.push(BookmarkNode {
            id,
            title: if title.is_empty() { url.to_string() } else { title.to_string() },
            url: Some(url.to_string()),
            created_at,
            children: Vec::new(),
        });
        Some(id)
    }

    /// Find or create a folder path like `Dev/Rust` under root.
    pub fn ensure_folder_path(&mut self, path: &str, created_at: i64) -> u64 {
        let mut current = 0u64;
        for part in path.split('/').map(str::trim).filter(|p| !p.is_empty()) {
            let existing = Self::find_ref(&self.root, current).and_then(|n| {
                n.children
                    .iter()
                    .find(|c| c.is_folder() && c.title == part)
                    .map(|c| c.id)
            });
            current = match existing {
                Some(id) => id,
                None => self.add_folder(current, part, created_at).unwrap_or(current),
            };
        }
        current
    }

    /// Remove a node (folder removes its subtree). Root cannot be removed.
    pub fn remove(&mut self, id: u64) -> bool {
        fn remove_from(node: &mut BookmarkNode, id: u64) -> bool {
            if let Some(pos) = node.children.iter().position(|c| c.id == id) {
                node.children.remove(pos);
                return true;
            }
            node.children.iter_mut().any(|c| remove_from(c, id))
        }
        id != 0 && remove_from(&mut self.root, id)
    }

    pub fn rename(&mut self, id: u64, title: &str) -> bool {
        match Self::find_mut(&mut self.root, id) {
            Some(n) if id != 0 => {
                n.title = title.to_string();
                true
            }
            _ => false,
        }
    }

    /// Move node `id` into folder `new_parent_id`. Refuses cycles.
    pub fn move_to(&mut self, id: u64, new_parent_id: u64) -> bool {
        if id == 0 || id == new_parent_id {
            return false;
        }
        // Cycle check: new parent must not be inside the moved subtree.
        if let Some(node) = Self::find_ref(&self.root, id) {
            if Self::find_ref(node, new_parent_id).is_some() {
                return false;
            }
        } else {
            return false;
        }
        fn take(node: &mut BookmarkNode, id: u64) -> Option<BookmarkNode> {
            if let Some(pos) = node.children.iter().position(|c| c.id == id) {
                return Some(node.children.remove(pos));
            }
            node.children.iter_mut().find_map(|c| take(c, id))
        }
        let Some(node) = take(&mut self.root, id) else { return false };
        match Self::find_mut(&mut self.root, new_parent_id) {
            Some(parent) if parent.is_folder() => {
                parent.children.push(node);
                true
            }
            _ => false,
        }
    }

    pub fn count(&self) -> usize {
        fn count(node: &BookmarkNode) -> usize {
            node.children
                .iter()
                .map(|c| if c.is_folder() { count(c) } else { 1 })
                .sum()
        }
        count(&self.root)
    }

    pub fn is_bookmarked(&self, url: &str) -> bool {
        self.flatten().iter().any(|(_, _, u, _)| u == url)
    }

    /// All bookmarks as (id, title, url, folder_path).
    pub fn flatten(&self) -> Vec<(u64, String, String, String)> {
        fn walk(node: &BookmarkNode, path: &str, out: &mut Vec<(u64, String, String, String)>) {
            for child in &node.children {
                match &child.url {
                    Some(url) => out.push((
                        child.id,
                        child.title.clone(),
                        url.clone(),
                        path.to_string(),
                    )),
                    None => {
                        let p = if path.is_empty() {
                            child.title.clone()
                        } else {
                            format!("{path}/{}", child.title)
                        };
                        walk(child, &p, out);
                    }
                }
            }
        }
        let mut out = Vec::new();
        walk(&self.root, "", &mut out);
        out
    }

    /// Case-insensitive substring search over title + URL.
    /// Returns (id, title, url, folder_path), title matches first.
    pub fn search(&self, query: &str) -> Vec<(u64, String, String, String)> {
        let q = query.trim().to_ascii_lowercase();
        if q.is_empty() {
            return Vec::new();
        }
        let mut hits: Vec<(u8, u64, String, String, String)> = self
            .flatten()
            .into_iter()
            .filter_map(|(id, title, url, path)| {
                let rank = if title.to_ascii_lowercase().contains(&q) {
                    0
                } else if url.to_ascii_lowercase().contains(&q) {
                    1
                } else {
                    return None;
                };
                Some((rank, id, title, url, path))
            })
            .collect();
        hits.sort_by_key(|h| h.0);
        hits.into_iter().map(|(_, id, t, u, p)| (id, t, u, p)).collect()
    }

    // ---- Netscape HTML ----

    pub fn export_netscape_html(&self) -> String {
        fn esc(s: &str) -> String {
            s.replace('&', "&amp;")
                .replace('<', "&lt;")
                .replace('>', "&gt;")
                .replace('"', "&quot;")
        }
        fn write(node: &BookmarkNode, depth: usize, out: &mut String) {
            let pad = "    ".repeat(depth);
            for child in &node.children {
                match &child.url {
                    Some(url) => out.push_str(&format!(
                        "{pad}<DT><A HREF=\"{}\" ADD_DATE=\"{}\">{}</A>\n",
                        esc(url),
                        child.created_at,
                        esc(&child.title)
                    )),
                    None => {
                        out.push_str(&format!(
                            "{pad}<DT><H3 ADD_DATE=\"{}\">{}</H3>\n{pad}<DL><p>\n",
                            child.created_at,
                            esc(&child.title)
                        ));
                        write(child, depth + 1, out);
                        out.push_str(&format!("{pad}</DL><p>\n"));
                    }
                }
            }
        }
        let mut out = String::from(
            "<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<META HTTP-EQUIV=\"Content-Type\" \
             CONTENT=\"text/html; charset=UTF-8\">\n<TITLE>Bookmarks</TITLE>\n\
             <H1>Bookmarks</H1>\n<DL><p>\n",
        );
        write(&self.root, 1, &mut out);
        out.push_str("</DL><p>\n");
        out
    }

    /// Import Netscape HTML. Returns number of bookmarks imported.
    /// Tolerant parser: understands `<H3>folder</H3>`, `<DL>`/`</DL>`
    /// nesting and `<A HREF="...">title</A>` in any case.
    pub fn import_netscape_html(&mut self, html: &str, imported_at: i64) -> usize {
        fn unesc(s: &str) -> String {
            s.replace("&quot;", "\"")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&#39;", "'")
                .replace("&amp;", "&")
        }
        fn attr(tag: &str, name: &str) -> Option<String> {
            let lower = tag.to_ascii_lowercase();
            let pos = lower.find(&format!("{name}="))? + name.len() + 1;
            let rest = &tag[pos..];
            if let Some(stripped) = rest.strip_prefix('"') {
                stripped.find('"').map(|e| stripped[..e].to_string())
            } else {
                let end = rest.find([' ', '>']).unwrap_or(rest.len());
                Some(rest[..end].to_string())
            }
        }
        let mut stack: Vec<u64> = vec![0];
        let mut pending_folder: Option<u64> = None;
        let mut count = 0;
        let lower_all = html.to_ascii_lowercase();
        let mut i = 0;
        while i < html.len() {
            let Some(rel) = lower_all[i..].find('<') else { break };
            let start = i + rel;
            let Some(rel_end) = html[start..].find('>') else { break };
            let tag = &html[start..start + rel_end + 1];
            let tag_lower = tag.to_ascii_lowercase();
            let after = start + rel_end + 1;
            if tag_lower.starts_with("<h3") {
                if let Some(close) = lower_all[after..].find("</h3>") {
                    let title = unesc(html[after..after + close].trim());
                    let parent = *stack.last().unwrap_or(&0);
                    pending_folder = self.add_folder(parent, &title, imported_at);
                    i = after + close + 5;
                    continue;
                }
            } else if tag_lower.starts_with("<dl") {
                if let Some(folder) = pending_folder.take() {
                    stack.push(folder);
                }
            } else if tag_lower.starts_with("</dl") {
                if stack.len() > 1 {
                    stack.pop();
                }
            } else if tag_lower.starts_with("<a ") || tag_lower.starts_with("<a>") {
                if let (Some(href), Some(close)) =
                    (attr(tag, "href"), lower_all[after..].find("</a>"))
                {
                    let title = unesc(html[after..after + close].trim());
                    let parent = *stack.last().unwrap_or(&0);
                    if !href.is_empty()
                        && self.add_bookmark(parent, &title, &unesc(&href), imported_at).is_some()
                    {
                        count += 1;
                    }
                    i = after + close + 4;
                    continue;
                }
            }
            i = after;
        }
        count
    }

    // ---- JSON (flat array with folder paths; our own interchange) ----

    pub fn export_json(&self) -> String {
        let items: Vec<String> = self
            .flatten()
            .iter()
            .map(|(_, title, url, path)| {
                format!(
                    "{{\"title\":\"{}\",\"url\":\"{}\",\"folder\":\"{}\"}}",
                    json_escape(title),
                    json_escape(url),
                    json_escape(path)
                )
            })
            .collect();
        format!("[{}]", items.join(","))
    }

    /// Import the flat JSON produced by `export_json` (also accepts
    /// objects missing `folder`). Returns bookmarks imported.
    pub fn import_json(&mut self, json: &str, imported_at: i64) -> usize {
        fn field(obj: &str, name: &str) -> Option<String> {
            let pat = format!("\"{name}\"");
            let start = obj.find(&pat)? + pat.len();
            let rest = obj[start..].trim_start().strip_prefix(':')?.trim_start();
            let rest = rest.strip_prefix('"')?;
            let mut out = String::new();
            let mut chars = rest.chars();
            while let Some(c) = chars.next() {
                match c {
                    '"' => return Some(out),
                    '\\' => match chars.next() {
                        Some('n') => out.push('\n'),
                        Some('t') => out.push('\t'),
                        Some(other) => out.push(other),
                        None => break,
                    },
                    c => out.push(c),
                }
            }
            None
        }
        let mut count = 0;
        // Split top-level objects by "},{" boundaries (fields contain no
        // unescaped braces in practice for title/url/folder).
        for obj in json.split("},{") {
            let (Some(title), Some(url)) = (field(obj, "title"), field(obj, "url")) else {
                continue;
            };
            let folder = field(obj, "folder").unwrap_or_default();
            let parent = self.ensure_folder_path(&folder, imported_at);
            if self.add_bookmark(parent, &title, &url, imported_at).is_some() {
                count += 1;
            }
        }
        count
    }
}
