use data_url::DataUrl;
use dom_smoothie::{Config, Readability, ReadabilityError, dom_query::NodeRef};
use html_escape::{encode_double_quoted_attribute, encode_text};
use percent_encoding::percent_decode_str;
use std::collections::HashSet;
use std::fmt::Write;

pub(crate) const MAX_IMAGES: u8 = u8::MAX;
const SVG_NS: &str = "http://www.w3.org/2000/svg";
const SVG_NODE_LIMIT: u32 = 100_000;
// roxmltree reserves one slot per '<' or '=' before applying its node limit.
// Allow two tags and two attributes per node on average, including dense charts.
const SVG_RESERVATION_LIMIT: usize = 4 * SVG_NODE_LIMIT as usize;

#[derive(Debug, PartialEq, thiserror::Error)]
pub enum SvgError {
    #[error("empty SVG data")]
    Empty,
    #[error("SVG is not UTF-8")]
    InvalidEncoding,
    #[error("invalid XML: {detail}")]
    InvalidXml { detail: String },
    #[error("expected an svg root element")]
    InvalidRoot,
    #[error("invalid SVG namespace")]
    InvalidNamespace,
    #[error("SVG exceeds parser limits")]
    ComplexityLimit,
    #[error("entity declarations are not supported")]
    EntityDeclaration,
    #[error("processing instructions are not supported")]
    ProcessingInstruction,
    #[error("foreignObject element")]
    ForeignObject,
    #[error("external reference in {element}")]
    ExternalReference { element: String },
}

impl From<roxmltree::Error> for SvgError {
    fn from(error: roxmltree::Error) -> Self {
        use roxmltree::Error;
        match error {
            Error::NodesLimitReached
            | Error::AttributesLimitReached
            | Error::NamespacesLimitReached => Self::ComplexityLimit,
            Error::DtdDetected => Self::EntityDeclaration,
            _ => Self::InvalidXml {
                detail: error.to_string().chars().take(240).collect(),
            },
        }
    }
}

// Only serve the root element as an isolated image. Drop XML declarations,
// stylesheets and legacy public doctypes. Never resolve external entities.
pub fn prepare_svg(data: &[u8]) -> Result<Vec<u8>, SvgError> {
    let text = std::str::from_utf8(data)
        .map_err(|_| SvgError::InvalidEncoding)?
        .trim_start_matches('\u{feff}')
        .trim();
    if text.is_empty() {
        return Err(SvgError::Empty);
    }
    if !text.starts_with('<') {
        return Err(SvgError::InvalidRoot);
    }
    if text
        .matches(['<', '='])
        .nth(SVG_RESERVATION_LIMIT)
        .is_some()
    {
        return Err(SvgError::ComplexityLimit);
    }
    let options = roxmltree::ParsingOptions {
        allow_dtd: !text.contains("<!ENTITY"),
        nodes_limit: SVG_NODE_LIMIT,
        ..Default::default()
    };
    let doc = roxmltree::Document::parse_with_options(text, options)?;
    let root = doc.root_element();
    if root.tag_name().name() != "svg" {
        return Err(SvgError::InvalidRoot);
    }
    if !matches!(root.tag_name().namespace(), None | Some(SVG_NS)) {
        return Err(SvgError::InvalidNamespace);
    }
    // Copy the original XML in document order, omitting whole script subtrees
    // and event attributes. Preserve namespaces, text, paths and internal links.
    let mut output = String::with_capacity(root.range().len());
    let mut cursor = root.range().start;
    for node in root.descendants() {
        if node.range().start < cursor {
            continue;
        }
        if node.is_pi() {
            return Err(SvgError::ProcessingInstruction);
        }
        let element = node.tag_name().name();
        if element.eq_ignore_ascii_case("script") {
            output.push_str(&text[cursor..node.range().start]);
            cursor = node.range().end;
            continue;
        }
        if element == "foreignObject" {
            return Err(SvgError::ForeignObject);
        }
        if node == root && root.tag_name().namespace().is_none() {
            // Inline HTML SVGs inherit their namespace from the HTML parser.
            if !text[cursor..].starts_with("<svg") {
                return Err(SvgError::InvalidRoot);
            }
            write!(output, r#"<svg xmlns="{SVG_NS}""#).unwrap();
            cursor += "<svg".len();
        }
        for attr in node.attributes() {
            if attr
                .name()
                .get(..2)
                .is_some_and(|s| s.eq_ignore_ascii_case("on"))
            {
                output.push_str(&text[cursor..attr.range().start]);
                cursor = attr.range().end;
            }
            if attr.name() == "href" && !attr.value().starts_with('#') {
                return Err(SvgError::ExternalReference {
                    element: element.chars().take(80).collect(),
                });
            }
        }
    }
    output.push_str(&text[cursor..root.range().end]);
    Ok(output.into_bytes())
}

#[derive(Debug, PartialEq)]
pub enum ArticleImage {
    Url { url: String },
    Svg { data: Vec<u8> },
}

fn picture_scheme(media: &str) -> Option<&'static str> {
    let (key, value) = media
        .trim()
        .strip_prefix('(')?
        .strip_suffix(')')?
        .split_once(':')?;
    if !key.trim().eq_ignore_ascii_case("prefers-color-scheme") {
        return None;
    }
    ["dark", "light"]
        .into_iter()
        .find(|name| value.trim().eq_ignore_ascii_case(name))
}

impl ArticleImage {
    fn from_source(node: NodeRef<'_>) -> Option<Self> {
        // Keep in sync with the raster formats and SVG accepted by ArticleDownloader.
        let mime = node.attr_or("type", "");
        let mime = mime.split(';').next()?.trim().to_ascii_lowercase();
        if !matches!(
            mime.as_str(),
            "" | "image/jpeg"
                | "image/jpg"
                | "image/png"
                | "image/gif"
                | "image/webp"
                | "image/avif"
                | "image/svg+xml"
        ) {
            return None;
        }
        node.attr("srcset")?.split(", ").find_map(|candidate| {
            let image = Self::from_img(candidate.split_whitespace().next()?, "");
            image.usable_in_picture().then_some(image)
        })
    }

    fn usable_in_picture(&self) -> bool {
        match self {
            Self::Url { url } => {
                let path = url.split(['?', '#']).next().unwrap_or_default();
                !url.is_empty()
                    && url.len() <= 8192
                    && !path
                        .rsplit_once('.')
                        .is_some_and(|(_, ext)| ext.eq_ignore_ascii_case("jxl"))
            }
            Self::Svg { data } => !data.is_empty(),
        }
    }

    fn from_node(img: NodeRef<'_>) -> Self {
        Self::from_img(&img.attr_or("src", ""), &img.attr_or("srcset", ""))
    }

    fn from_img(src: &str, srcset: &str) -> Self {
        let url = std::iter::once(src)
            .chain(
                srcset
                    .split(", ")
                    .filter_map(|s| s.split_whitespace().next()),
            )
            .find(|url| web_url(url));
        if let Some(url) = url {
            return Self::Url { url: url.into() };
        }
        let embedded = if src.is_empty() {
            srcset.split_whitespace().next().unwrap_or_default()
        } else {
            src
        };
        if let Ok(data) = DataUrl::process(embedded)
            && data.mime_type().matches("image", "svg+xml")
        {
            return Self::Svg {
                data: data
                    .decode_to_vec()
                    .map(|(data, _)| data)
                    .unwrap_or_default(),
            };
        }
        Self::Url { url: String::new() }
    }
}

#[derive(Debug)]
pub enum SkippedImage {
    NoUrl { alt: String },
    LongUrl { url: String },
    Limit { url: Option<String> },
}

#[derive(Debug, Default)]
pub struct ExtractedArticle {
    pub title: String,
    pub html: String,
    pub images: Vec<ArticleImage>,
    pub skipped_images: Vec<SkippedImage>,
}

pub fn extract(
    html: String,
    url: &str,
    max_images: u8,
) -> Result<ExtractedArticle, ReadabilityError> {
    let config = Config {
        strict_visibility: true,
        max_elements_to_parse: 40_000,
        ..Config::default()
    };
    let reader = Readability::new(html, Some(url), Some(config))?;
    // Readability drops childless anchors without href, including footnote targets.
    reader
        .doc
        .select("a[name]:not([href]):empty, a[id]:not([href]):empty")
        .set_text("");
    let article = reader.extract()?;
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
    let mut anchors = localize_links(root, url);
    result.render(root, 0, &mut anchors, max_images);
    Ok(result)
}

// Readability leaves bare fragments intact and resolves relative paths against
// the final response URL. Keep the query when deciding if it is the same page.
fn localize_links(root: NodeRef<'_>, url: &str) -> HashSet<String> {
    let page = url.split('#').next().unwrap_or_default();
    let mut targets = HashSet::new();
    let mut links = Vec::new();
    for node in root.descendants_it().filter(NodeRef::is_element) {
        if let Some(id) = node.attr("id") {
            targets.insert(id.to_string());
        }
        if node.has_name("a") {
            if let Some(name) = node.attr("name") {
                targets.insert(name.to_string());
            }
            links.push(node);
        }
    }

    // Only keep referenced targets. Prefix them to avoid collisions with IDs
    // generated by the reader's table of contents.
    let mut referenced = HashSet::new();
    for link in links {
        let href = link.attr_or("href", "");
        let Some((base, fragment)) = href.trim().split_once('#') else {
            continue;
        };
        if !base.is_empty() && base != page {
            continue;
        }
        let target = percent_decode_str(fragment).decode_utf8().ok();
        if let Some(id) = target.filter(|id| !id.is_empty() && targets.contains(id.as_ref())) {
            referenced.insert(id.into_owned());
            link.set_attr("href", &format!("#ref-{fragment}"));
        } else if fragment.is_empty() || fragment.eq_ignore_ascii_case("top") {
            link.set_attr("href", "#top");
        } else {
            // The target may have been discarded along with the page navigation.
            link.remove_attr("href");
        }
    }
    referenced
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
        "picture",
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
        if matches!(tag, "br" | "hr" | "/a" | "/span")
            || container_tag(tag.strip_prefix('/').unwrap_or(tag))
        {
            return true;
        }
        if let Some(href) = tag
            .strip_prefix("a href=\"")
            .and_then(|s| s.strip_suffix('"'))
        {
            return (web_url(href) || href == "#top" || href.starts_with("#ref-"))
                && !href.contains('"');
        }
        if let Some((name, id)) = tag
            .strip_suffix('"')
            .and_then(|s| s.split_once(" id=\"ref-"))
        {
            return (name == "span" || container_tag(name) && name != "picture")
                && !id.is_empty()
                && !id.contains('"');
        }
        if let Some(source) = tag.strip_prefix("source media=\"(prefers-color-scheme: ") {
            return source
                .strip_suffix('"')
                .and_then(|s| s.split_once(")\" srcset=\"images/"))
                .is_some_and(|(scheme, index)| {
                    matches!(scheme, "dark" | "light")
                        && index.parse::<u8>().is_ok_and(|i| i < MAX_IMAGES)
                });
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
    fn image_index(
        &mut self,
        image: ArticleImage,
        alt: &str,
        max_images: u8,
    ) -> Result<usize, SkippedImage> {
        if let Some(index) = self.images.iter().position(|u| *u == image) {
            return Ok(index);
        }
        // Keep inline data and unbounded URLs out of diagnostics.
        if let ArticleImage::Url { url } = &image {
            if url.is_empty() {
                return Err(SkippedImage::NoUrl {
                    alt: alt.chars().take(160).collect(),
                });
            }
            if url.len() > 8192 {
                return Err(SkippedImage::LongUrl {
                    url: url.chars().take(256).collect(),
                });
            }
        }
        if self.images.len() >= usize::from(max_images) {
            return Err(SkippedImage::Limit {
                url: match image {
                    ArticleImage::Url { url } => Some(url.chars().take(512).collect()),
                    ArticleImage::Svg { .. } => None,
                },
            });
        }
        self.images.push(image);
        Ok(self.images.len() - 1)
    }

    fn add_image(&mut self, image: ArticleImage, alt: &str, max_images: u8) -> Option<usize> {
        match self.image_index(image, alt, max_images) {
            Ok(index) => Some(index),
            Err(skipped) => {
                self.skipped_images.push(skipped);
                None
            }
        }
    }

    fn render_image(&mut self, index: Option<usize>, alt: &str) {
        if let Some(i) = index {
            write!(
                self.html,
                r#"<img src="images/{i}" alt="{}">"#,
                encode_double_quoted_attribute(alt)
            )
            .unwrap();
        } else {
            self.html.push_str(&encode_text(alt));
        }
    }

    fn render_picture(&mut self, picture: NodeRef<'_>, max_images: u8) -> bool {
        let mut sources = Vec::new();
        let mut default = None;
        let mut fallback_image = None;
        for node in picture.children_it(false) {
            if node.has_name("img") {
                fallback_image = Some(node);
                break;
            }
            // The first matching source wins for each theme. An unconditional
            // source covers every theme that hasn't already matched.
            if !node.has_name("source") || default.is_some() || sources.len() == 2 {
                continue;
            }
            let media = node.attr_or("media", "");
            let media = media.trim();
            if media.is_empty()
                || media.eq_ignore_ascii_case("all")
                || media.eq_ignore_ascii_case("screen")
            {
                default = ArticleImage::from_source(node);
            } else if let Some(scheme) = picture_scheme(media)
                && !sources.iter().any(|(name, _)| *name == scheme)
                && let Some(image) = ArticleImage::from_source(node)
            {
                sources.push((scheme, image));
            }
        }
        let Some(img) = fallback_image else {
            return false;
        };
        if sources.is_empty() && default.is_none() {
            return false;
        }

        let alt = img.attr_or("alt", "");
        if default.is_none() && sources.len() == 1 {
            let image = ArticleImage::from_node(img);
            default = image.usable_in_picture().then_some(image);
        }
        let mut fallback = default.and_then(|image| self.add_image(image, &alt, max_images));
        if sources.is_empty() {
            self.render_image(fallback, &alt);
            return true;
        }
        self.html.push_str("<picture>");
        for (scheme, image) in sources {
            if let Some(i) = self.add_image(image, &alt, max_images) {
                fallback.get_or_insert(i);
                write!(
                    self.html,
                    r#"<source media="(prefers-color-scheme: {scheme})" srcset="images/{i}">"#
                )
                .unwrap();
            }
        }
        self.render_image(fallback, &alt);
        self.html.push_str("</picture>");
        true
    }

    fn render_anchor(&mut self, id: &str) {
        write!(
            self.html,
            r#"<span id="ref-{}"></span>"#,
            encode_double_quoted_attribute(id)
        )
        .unwrap();
    }

    // Readability chooses the content, but its DOM still includes untrusted markup.
    // Rebuild a small set of elements, never copying raw HTML or remote image sources.
    fn render(
        &mut self,
        node: NodeRef<'_>,
        depth: usize,
        anchors: &mut HashSet<String>,
        max_images: u8,
    ) {
        if depth > 100 {
            return;
        }
        if node.is_text() {
            self.html.push_str(&encode_text(&node.text()));
            return;
        }
        let Some(name) = node.node_name() else { return };
        let id = node.attr("id").and_then(|id| anchors.take(id.as_ref()));
        // Unwrapped tags and legacy named anchors still need a scroll target.
        if let Some(id) = &id
            && (!container_tag(&name) || name.as_ref() == "picture")
        {
            self.render_anchor(id);
        }
        let tag = match name.as_ref() {
            "script" | "style" | "noscript" | "iframe" | "object" | "template" => return,
            "picture" if self.render_picture(node, max_images) => return,
            "picture" => "",
            "img" | "svg" => {
                let (image, alt) = if name.as_ref() == "svg" {
                    // Keep SVG markup out of the reader document, even for inline drawings.
                    // HTML supplies the xlink namespace implicitly and serializes
                    // non-breaking spaces as a named entity that XML doesn't know.
                    let mut svg = node.html().replace("&nbsp;", "\u{a0}");
                    if svg.contains("xlink:") && !node.has_attr("xlink") {
                        svg.insert_str(
                            "<svg".len(),
                            r#" xmlns:xlink="http://www.w3.org/1999/xlink""#,
                        );
                    }
                    let data = svg.into_bytes();
                    (ArticleImage::Svg { data }, node.attr_or("aria-label", ""))
                } else {
                    (ArticleImage::from_node(node), node.attr_or("alt", ""))
                };
                let index = self.add_image(image, &alt, max_images);
                self.render_image(index, &alt);
                return;
            }
            "br" | "hr" => {
                write!(self.html, "<{name}>").unwrap();
                return;
            }
            "a" => {
                if let Some(name) = node
                    .attr("name")
                    .and_then(|name| anchors.take(name.as_ref()))
                {
                    self.render_anchor(&name);
                }
                let href = node.attr_or("href", "");
                let href = href.trim();
                if web_url(href) || href.starts_with('#') {
                    write!(
                        self.html,
                        r#"<a href="{}">"#,
                        encode_double_quoted_attribute(href)
                    )
                    .unwrap();
                    "a"
                } else {
                    ""
                }
            }
            tag if container_tag(tag) => {
                if let Some(id) = id {
                    write!(
                        self.html,
                        r#"<{tag} id="ref-{}">"#,
                        encode_double_quoted_attribute(&id)
                    )
                    .unwrap();
                } else {
                    write!(self.html, "<{tag}>").unwrap();
                }
                tag
            }
            _ => "",
        };
        for child in node.children_it(false) {
            self.render(child, depth + 1, anchors, max_images);
        }
        if !tag.is_empty() {
            write!(self.html, "</{tag}>").unwrap();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn url(value: &str) -> ArticleImage {
        ArticleImage::Url { url: value.into() }
    }

    #[test]
    fn localizes_links_to_the_same_article_and_keeps_only_their_targets() {
        let html = format!(
            r##"<article><p>{}</p>
            <p><a href="#section-0">Next</a> <a href="/post?v=1#note">Note</a>
            <a href="https://example.com/post?v=1#%D0%AF">Letter</a>
            <a href="/post?v=2#note">Other version</a>
            <a href="https://other.org/post?v=1#note">Other site</a></p>
            <h2 id="section-0" onclick="evil()">Next section</h2>
            <p id="unused">Here is a <span id="Я">letter</span> and a footnote
            <a name="note"></a> with text.</p><p id="section-0">Duplicate.</p>
            <p><a href="#">Start</a> <a href="#missing">Missing section</a></p></article>"##,
            "Real article, with words. ".repeat(45)
        );
        let result = extract(html, "https://example.com/post?v=1#start", MAX_IMAGES).unwrap();
        let html = result.html;
        assert!(valid_saved_html(&html), "{html}");
        for expected in [
            r##"<a href="#ref-section-0">Next</a>"##,
            r##"<a href="#ref-note">Note</a>"##,
            r##"<a href="#ref-%D0%AF">Letter</a>"##,
            r##"<a href="#top">Start</a>"##,
            "Missing section</p>",
            r#"<h2 id="ref-section-0">Next section</h2>"#,
            r#"<span id="ref-note"></span>"#,
            r#"<span id="ref-Я"></span>"#,
            "https://example.com/post?v=2#note",
            "https://other.org/post?v=1#note",
        ] {
            assert!(html.contains(expected), "missing {expected} in {html}");
        }
        assert_eq!(html.matches(r#"id="ref-section-0""#).count(), 1);
        assert!(!html.contains("unused"));
        assert!(!html.contains("missing"));
        assert!(!html.contains("evil"));
        assert!(!valid_saved_html(r#"<h2 id="ref-x" onclick="bad()">"#));
        assert!(!valid_saved_html(r##"<a href="#ref-x" onclick="bad()">"##));
        assert!(!valid_saved_html(r#"<script id="ref-x">"#));
    }

    #[test]
    fn preserves_whitespace_when_stripping_syntax_highlighting() {
        let html = format!(
            r#"<article><p>{}</p>
            <figure class="code-block"><span class="language-tag">Rust</span><code class="scroll-wrapper"><a-k>fn</a-k> <a-f>is_good</a-f><a-p>()</a-p> -&gt; <a-t>bool</a-t> <a-p>{{</a-p>
    <a-co>true</a-co>
<a-p>}}</a-p>

<a-k>fn</a-k> <a-f>main</a-f>() {{}}</code></figure></article>"#,
            "Real article, with words. ".repeat(45)
        );
        let result = extract(html, "https://example.com/post", MAX_IMAGES).unwrap();
        assert!(
            result
                .html
                .contains("<code>fn is_good() -&gt; bool {\n    true\n}\n\nfn main() {}</code>"),
            "{}",
            result.html
        );
    }

    #[test]
    fn prefers_supported_picture_sources_in_document_order() {
        let html = format!(
            r#"<article><p>{}</p>
            <picture>
              <source type="image/jxl" srcset="/unsupported">
              <source srcset="/unsupported.JXL?v=1">
              <source type="IMAGE/WEBP" srcset="/photo.webp 1x, /large.webp 2x">
              <source type="image/png" srcset="/photo.png">
              <img src="/photo.jxl" alt="Photo &amp; text">
            </picture>
            <picture>
              <source type="image/jxl" srcset="/photo.jxl">
              <img src="/fallback.png" alt="Fallback">
            </picture>
            <picture>
              <source media="(prefers-color-scheme: dark)" srcset="/night.svg">
              <img src="/day.jxl" alt="Diagram">
            </picture></article>"#,
            "Real article, with words. ".repeat(45)
        );
        let result = extract(html, "https://example.com/post", MAX_IMAGES).unwrap();
        assert_eq!(
            result.images,
            [
                url("https://example.com/photo.webp"),
                url("https://example.com/fallback.png"),
                url("https://example.com/night.svg"),
            ]
        );
        assert!(result.skipped_images.is_empty());
        assert!(valid_saved_html(&result.html));
        assert!(
            result
                .html
                .contains(r#"<img src="images/0" alt="Photo &amp; text">"#)
        );
        assert!(
            result
                .html
                .contains(r#"<img src="images/2" alt="Diagram">"#)
        );
    }

    #[test]
    fn uses_img_only_for_a_theme_without_a_matching_source() {
        let html = format!(
            r#"<article><p>{}</p>
            <picture>
              <source media="(prefers-color-scheme: dark)" srcset="/assets/dark.svg" type="image/svg+xml">
              <img src="/assets/light.svg" alt="First, compute all the work." width="1280" loading="lazy">
            </picture>
            <picture>
              <source media="(PREFERS-COLOR-SCHEME:light)" srcset="/assets/light.svg 1x, /large.svg 2x">
              <source media="(min-width: 600px)" srcset="/wide.svg">
              <source media="(prefers-color-scheme: dark)" srcset="/assets/dark.svg" onerror="evil()">
              <img src="/other.png" alt="&quot; &amp;">
            </picture></article>"#,
            "Real article, with words. ".repeat(45)
        );
        let result = extract(html, "https://example.com/post", MAX_IMAGES).unwrap();
        assert_eq!(
            result.images,
            [
                url("https://example.com/assets/light.svg"),
                url("https://example.com/assets/dark.svg"),
            ]
        );
        assert!(result.skipped_images.is_empty());
        assert!(valid_saved_html(&result.html));
        assert!(result.html.contains(r#"<picture><source media="(prefers-color-scheme: dark)" srcset="images/1"><img src="images/0" alt="First, compute all the work."></picture>"#));
        assert!(
            result
                .html
                .contains(r#"<source media="(prefers-color-scheme: light)" srcset="images/0">"#)
        );
        assert!(!result.html.contains("evil"));
        assert!(!valid_saved_html(
            &result.html.replace("images/1", "https://example.org/a")
        ));
        assert!(!valid_saved_html(
            &result.html.replace("images/1", "images/255")
        ));
        assert!(!valid_saved_html(
            &result.html.replace("dark", "dark\" onerror=\"bad")
        ));
    }

    #[test]
    fn keeps_svg_out_of_reader_html_and_caches_it_as_an_image() {
        let html = format!(
            r##"<article><p>{}</p>
            <svg viewBox="0 0 20 20" aria-label="diagram"><circle id="c" r="5"/>
            <use xlink:href="#c"/><text>A&nbsp;B</text></svg>
            <img src="data:image/svg+xml,%3Csvg%2F%3E">
            <img src="data:image/svg+xml;base64,PHN2Zy8+">
            </article>"##,
            "Real article, with words. ".repeat(45)
        );
        let result = extract(html, "https://example.com/post", MAX_IMAGES).unwrap();
        assert!(valid_saved_html(&result.html));
        assert!(
            result
                .html
                .contains(r#"<img src="images/0" alt="diagram">"#)
        );
        assert_eq!(result.html.matches("src=\"images/1\"").count(), 2);
        let [
            ArticleImage::Svg { data },
            ArticleImage::Svg { data: embedded },
        ] = result.images.as_slice()
        else {
            panic!("unexpected images: {:?}", result.images);
        };
        let svg = String::from_utf8(prepare_svg(data).unwrap()).unwrap();
        assert!(svg.contains("viewBox="));
        assert!(svg.contains(SVG_NS));
        assert!(svg.contains("<circle"));
        assert!(svg.contains("xlink:href"));
        assert!(svg.contains("A\u{a0}B"));
        assert_eq!(embedded, b"<svg/>");
    }

    #[test]
    fn validates_standalone_svg_and_discards_the_prolog() {
        let svg = r##"<svg xmlns="http://www.w3.org/2000/svg"><use href="#id"/></svg>"##;
        let xml = format!(
            "\u{feff}<?xml version='1.0'?><!-- diagram --><!DOCTYPE svg PUBLIC 'svg' 'svg.dtd'>{svg}"
        );
        assert_eq!(prepare_svg(xml.as_bytes()).unwrap(), svg.as_bytes());
    }

    #[test]
    fn keeps_static_svg_content_and_strips_scripts_and_handlers() {
        let input = r##"<?xml version="1.0"?><svg onload="init(evt)" width="500" xmlns:s="http://www.w3.org/2000/svg">
          <style>.frame {fill: red}</style>
          <script><![CDATA[if (x < y) alert(x);]]></script>
          <g id="frame" onClick='run()' onmouseover = "run()" class="frame">
            <s:script href="remote.js"><script/><image href="skip"/></s:script>
            <title>График</title><rect width="100" height="25"/>
          </g>
          <use href="#frame" onfocus="run()"/><script/>
        </svg>"##;
        let bytes = prepare_svg(input.as_bytes()).unwrap();
        let svg = std::str::from_utf8(&bytes).unwrap();
        let doc = roxmltree::Document::parse(svg).unwrap();
        assert_eq!(doc.root_element().tag_name().namespace(), Some(SVG_NS));
        assert_eq!(doc.root_element().attribute("width"), Some("500"));
        assert!(svg.contains(r#"<title>График</title><rect width="100" height="25"/>"#));
        assert!(svg.contains(r##"href="#frame""##));
        assert!(svg.contains("<style>.frame {fill: red}</style>"));
        for removed in ["script", "init(", "alert(", "run()", "remote.js", "skip"] {
            assert!(!svg.contains(removed));
        }
        assert_eq!(prepare_svg(&bytes).unwrap(), bytes);
    }

    #[test]
    fn accepts_dense_charts_but_bounds_nodes_and_initial_reservations() {
        let frame = r#"<g><title>Frame</title><rect x="1" y="1" width="1" height="2" fill="red"/><text x="1" y="2"/></g>"#;
        let chart = format!("<svg>{}</svg>", frame.repeat(19_000));
        assert!(prepare_svg(chart.as_bytes()).is_ok());
        let too_many = format!("<svg>{}</svg>", "<g/>".repeat(SVG_NODE_LIMIT as usize));
        assert_eq!(
            prepare_svg(too_many.as_bytes()),
            Err(SvgError::ComplexityLimit)
        );
        assert_eq!(
            prepare_svg(&vec![b'<'; SVG_RESERVATION_LIMIT + 1]),
            Err(SvgError::ComplexityLimit)
        );
    }

    #[test]
    fn reports_the_specific_svg_rejection_without_attribute_values() {
        use SvgError::*;
        assert_eq!(prepare_svg(b""), Err(Empty));
        assert_eq!(prepare_svg(&[0xff]), Err(InvalidEncoding));
        for invalid in ["<svg>", "<svg/><svg/>"] {
            assert!(
                matches!(prepare_svg(invalid.as_bytes()), Err(InvalidXml { detail }) if !detail.is_empty())
            );
        }
        for (invalid, reason) in [
            ("<html><svg/></html>", InvalidRoot),
            ("<svgx/>", InvalidRoot),
            ("<svg xmlns='urn:other'/>", InvalidNamespace),
            ("<svg xmlns=''/>", InvalidNamespace),
            (
                "<svg onload='init()'><script/><foreignObject/></svg>",
                ForeignObject,
            ),
            ("<svg><foreignObject/></svg>", ForeignObject),
            ("<svg><?test data?></svg>", ProcessingInstruction),
            (
                "<svg><image href='https://example.org'/></svg>",
                ExternalReference {
                    element: "image".into(),
                },
            ),
            (
                "<!DOCTYPE svg [<!ENTITY x 'test'>]><svg>&x;</svg>",
                EntityDeclaration,
            ),
        ] {
            assert_eq!(prepare_svg(invalid.as_bytes()), Err(reason), "{invalid}");
        }
    }

    #[test]
    fn reports_skipped_images_and_reuses_cached_urls_at_the_limit() {
        let mut article = ExtractedArticle::default();
        for index in 0..MAX_IMAGES {
            let source = format!("https://example.org/{index}");
            assert_eq!(
                article.image_index(url(&source), "", MAX_IMAGES).unwrap(),
                usize::from(index)
            );
        }
        assert_eq!(
            article
                .image_index(url("https://example.org/0"), "", MAX_IMAGES)
                .unwrap(),
            0
        );
        assert!(matches!(
            article.image_index(url("https://example.org/extra"), "", MAX_IMAGES),
            Err(SkippedImage::Limit { url: Some(url) }) if url == "https://example.org/extra"
        ));
        assert!(matches!(
            article.image_index(
                ArticleImage::Svg {
                    data: b"<svg/>".to_vec()
                },
                "",
                MAX_IMAGES
            ),
            Err(SkippedImage::Limit { url: None })
        ));
        assert!(matches!(
            article.image_index(url(""), "photo", MAX_IMAGES),
            Err(SkippedImage::NoUrl { alt }) if alt == "photo"
        ));
        assert!(matches!(
            article.image_index(url(&"a".repeat(8193)), "", MAX_IMAGES),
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
        let result = extract(html, "https://example.com/post", MAX_IMAGES).unwrap();
        assert!(valid_saved_html(&result.html));
        assert_eq!(result.title, "Example story about databases");
        assert_eq!(result.images, [url("https://example.com/photo.jpg")]);
        assert_eq!(result.html.matches("src=\"images/0\"").count(), 2);
        assert!(result.html.contains("<strong>Bold</strong>"));
        assert!(result.html.contains("https://example.com/news"));
        assert!(result.html.contains("&lt;script&gt;"));
        assert!(!result.html.contains("evil"));
        assert!(!result.html.contains("photo.jpg"));
    }
}
