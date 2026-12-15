use dom_smoothie::{Config, Readability, ReadabilityError, dom_query::NodeRef};
use html_escape::{encode_double_quoted_attribute, encode_text};
use std::fmt::Write;

pub(crate) const MAX_IMAGES: u8 = 60;

#[derive(Debug)]
pub enum SkippedImage {
    NoUrl { alt: String },
    LongUrl { url: String },
    Limit { url: String },
}

#[derive(Debug, Default)]
pub struct ExtractedArticle {
    pub title: String,
    pub html: String,
    pub images: Vec<String>,
    pub skipped_images: Vec<SkippedImage>,
}

pub fn extract(html: String, url: &str) -> Result<ExtractedArticle, ReadabilityError> {
    let config = Config {
        strict_visibility: true,
        max_elements_to_parse: 40_000,
        ..Config::default()
    };
    let article = Readability::new(html, Some(url), Some(config))?.extract()?;
    let root = article.root();
    let text = root.text();
    let text = text.trim();
    if text.is_empty() {
        return Err(ReadabilityError::GrabFailed);
    }
    let title = article.metadata.title.trim();
    let mut result = ExtractedArticle {
        title: if title.is_empty() { text } else { title }
            .chars()
            .take(300)
            .collect(),
        ..Default::default()
    };
    result.render(root, 0);
    Ok(result)
}

pub(crate) fn web_url(url: &str) -> bool {
    url.get(..8)
        .is_some_and(|s| s.eq_ignore_ascii_case("https://"))
        || url
            .get(..7)
            .is_some_and(|s| s.eq_ignore_ascii_case("http://"))
}

fn container_tag(tag: &str) -> bool {
    const TAGS: &[&str] = &[
        "p",
        "div",
        "h1",
        "h2",
        "h3",
        "h4",
        "h5",
        "h6",
        "blockquote",
        "pre",
        "code",
        "ul",
        "ol",
        "li",
        "figure",
        "figcaption",
        "em",
        "i",
        "b",
        "strong",
        "u",
        "s",
        "sub",
        "sup",
        "table",
        "tbody",
        "thead",
        "tr",
        "td",
        "th",
        "dl",
        "dt",
        "dd",
    ];
    TAGS.contains(&tag)
}

// The renderer escapes angle brackets in text and attributes. Accept only the exact
// markup it emits, so a backup cannot introduce active content into the offline reader.
pub(crate) fn valid_saved_html(html: &str) -> bool {
    html.split('<').skip(1).all(|part| {
        let Some((tag, _)) = part.split_once('>') else {
            return false;
        };
        if matches!(tag, "br" | "hr" | "/a") || container_tag(tag.strip_prefix('/').unwrap_or(tag))
        {
            return true;
        }
        if let Some(href) = tag
            .strip_prefix("a href=\"")
            .and_then(|s| s.strip_suffix('"'))
        {
            return web_url(href) && !href.contains('"');
        }
        if let Some((index, alt)) = tag
            .strip_prefix("img src=\"images/")
            .and_then(|s| s.strip_suffix('"'))
            .and_then(|s| s.split_once("\" alt=\""))
        {
            return index.parse::<u8>().is_ok_and(|i| i < MAX_IMAGES) && !alt.contains('"');
        }
        false
    })
}

impl ExtractedArticle {
    fn image_index(&mut self, src: &str, alt: &str) -> Result<usize, SkippedImage> {
        if let Some(index) = self.images.iter().position(|u| u == src) {
            return Ok(index);
        }
        // Keep inline data and unbounded URLs out of diagnostics.
        if src.is_empty() {
            return Err(SkippedImage::NoUrl {
                alt: alt.chars().take(160).collect(),
            });
        }
        if src.len() > 8192 {
            return Err(SkippedImage::LongUrl {
                url: src.chars().take(256).collect(),
            });
        }
        if self.images.len() >= usize::from(MAX_IMAGES) {
            return Err(SkippedImage::Limit {
                url: src.chars().take(512).collect(),
            });
        }
        self.images.push(src.to_string());
        Ok(self.images.len() - 1)
    }

    // Readability chooses the content, but its DOM still includes untrusted markup.
    // Rebuild a small set of elements, never copying raw HTML or remote image sources.
    fn render(&mut self, node: NodeRef<'_>, depth: usize) {
        if depth > 100 {
            return;
        }
        if node.is_text() {
            self.html.push_str(&encode_text(&node.text()));
            return;
        }
        let Some(name) = node.node_name() else { return };
        let tag = match name.as_ref() {
            "script" | "style" | "noscript" | "iframe" | "object" | "svg" | "template" => return,
            "img" => {
                let alt = node.attr_or("alt", "");
                let src = node.attr_or("src", "");
                let srcset = node.attr_or("srcset", "");
                let src = if web_url(&src) {
                    src.as_ref()
                } else {
                    srcset
                        .split(", ")
                        .filter_map(|item| item.split_whitespace().next())
                        .find(|url| web_url(url))
                        .unwrap_or_default()
                };
                match self.image_index(src, &alt) {
                    Ok(i) => write!(
                        self.html,
                        r#"<img src="images/{i}" alt="{}">"#,
                        encode_double_quoted_attribute(&alt)
                    )
                    .unwrap(),
                    Err(skipped) => {
                        self.skipped_images.push(skipped);
                        self.html.push_str(&encode_text(&alt));
                    }
                }
                return;
            }
            "br" | "hr" => {
                write!(self.html, "<{name}>").unwrap();
                return;
            }
            "a" => {
                let href = node.attr_or("href", "");
                if web_url(&href) {
                    write!(
                        self.html,
                        r#"<a href="{}">"#,
                        encode_double_quoted_attribute(&href)
                    )
                    .unwrap();
                    "a"
                } else {
                    ""
                }
            }
            tag if container_tag(tag) => {
                write!(self.html, "<{tag}>").unwrap();
                tag
            }
            _ => "",
        };
        for child in node.children_it(false) {
            self.render(child, depth + 1);
        }
        if !tag.is_empty() {
            write!(self.html, "</{tag}>").unwrap();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reports_skipped_images_and_reuses_cached_urls_at_the_limit() {
        let mut article = ExtractedArticle::default();
        for index in 0..MAX_IMAGES {
            let url = format!("https://example.org/{index}");
            assert_eq!(article.image_index(&url, "").unwrap(), usize::from(index));
        }
        assert_eq!(article.image_index("https://example.org/0", "").unwrap(), 0);
        assert!(matches!(
            article.image_index("https://example.org/extra", ""),
            Err(SkippedImage::Limit { url }) if url == "https://example.org/extra"
        ));
        assert!(matches!(
            article.image_index("", "photo"),
            Err(SkippedImage::NoUrl { alt }) if alt == "photo"
        ));
        assert!(matches!(
            article.image_index(&"a".repeat(8193), ""),
            Err(SkippedImage::LongUrl { url }) if url.len() == 256
        ));
    }

    #[test]
    fn keeps_content_and_localizes_images_without_inheriting_active_markup() {
        let html = format!(
            r#"<title>Example story about databases</title><article>
            <p onclick="evil()">{}</p><p><strong>Bold</strong> &lt;script&gt;
            <a href="/news" onfocus="evil()">News</a><a href="javascript:evil()">bad</a>
            <img src="/photo.jpg" onerror="evil()" alt="&quot; &amp;">
            <img src="/photo.jpg"><script>evil()</script></p></article>"#,
            "Real article, with words. ".repeat(45)
        );
        let result = extract(html, "https://example.com/post").unwrap();
        assert!(valid_saved_html(&result.html));
        assert_eq!(result.title, "Example story about databases");
        assert_eq!(result.images, ["https://example.com/photo.jpg"]);
        assert_eq!(result.html.matches("src=\"images/0\"").count(), 2);
        assert!(result.html.contains("<strong>Bold</strong>"));
        assert!(result.html.contains("https://example.com/news"));
        assert!(result.html.contains("&lt;script&gt;"));
        assert!(!result.html.contains("evil"));
        assert!(!result.html.contains("photo.jpg"));
    }
}
