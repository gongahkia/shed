package shed;

import java.awt.Color;
import java.awt.Font;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.commonmark.Extension;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.footnotes.FootnotesExtension;
import org.commonmark.ext.gfm.alerts.AlertsExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.heading.anchor.HeadingAnchorExtension;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.renderer.html.UrlSanitizer;
import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;

final class MarkdownPreviewRenderer {
    private static final Pattern FENCE = Pattern.compile("^(\\s{0,3})(`{3,}|~{3,})\\s*([^\\s`]*)[^`]*$");
    private static final Pattern IMAGE_TAG = Pattern.compile("<img\\s+([^>]*?)/?>");
    private static final Pattern ATTRIBUTE = Pattern.compile("\\b([A-Za-z][A-Za-z0-9-]*)=\"([^\"]*)\"");
    private static final Pattern IMAGE_DIMENSION = Pattern.compile("(?:[1-9][0-9]{0,3}%|[1-9][0-9]{0,3})");
    private static final List<Extension> EXTENSIONS = List.of(
        AutolinkExtension.create(), FootnotesExtension.create(), AlertsExtension.create(), StrikethroughExtension.create(),
        TablesExtension.create(), HeadingAnchorExtension.create(), TaskListItemsExtension.create()
    );
    private static final UrlSanitizer PREVIEW_URL_SANITIZER = new UrlSanitizer() {
        @Override public String sanitizeLinkUrl(String url) { return safeUrl(url); }
        @Override public String sanitizeImageUrl(String url) { return safeUrl(url); }
    };
    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();
    private static final HtmlRenderer HTML = HtmlRenderer.builder().extensions(EXTENSIONS).softbreak(" ").escapeHtml(false)
        .sanitizeUrls(true).urlSanitizer(PREVIEW_URL_SANITIZER).build();
    private static final PolicyFactory RAW_HTML_POLICY = new HtmlPolicyBuilder()
        .allowElements("a", "b", "blockquote", "br", "code", "del", "div", "em", "h1", "h2", "h3", "h4", "h5", "h6",
            "hr", "i", "img", "input", "li", "ol", "p", "pre", "s", "span", "strong", "sub", "sup", "table", "tbody", "td",
            "th", "thead", "tr", "u", "ul", "section")
        .allowWithoutAttributes("a", "b", "blockquote", "br", "code", "del", "div", "em", "h1", "h2", "h3", "h4", "h5", "h6",
            "hr", "i", "img", "input", "li", "ol", "p", "pre", "s", "span", "strong", "sub", "sup", "table", "tbody", "td",
            "th", "thead", "tr", "u", "ul", "section")
        .allowAttributes("class", "id").globally()
        .allowAttributes("align").onElements("div", "p", "img", "table", "td", "th")
        .allowAttributes("colspan", "rowspan").onElements("td", "th")
        .allowAttributes("start").matching(Pattern.compile("[0-9]{1,9}")).onElements("ol")
        .allowAttributes("href", "rel", "title").onElements("a")
        .allowAttributes("src", "alt", "width", "height", "title").onElements("img")
        .allowAttributes("type", "checked", "disabled").onElements("input")
        .allowUrlProtocols("http", "https", "mailto", "file")
        .toFactory();

    private MarkdownPreviewRenderer() {}

    static String render(String markdown, String title, Font font, Color background, Color foreground,
                         MarkdownPreviewAssets assets, File sourceFile) {
        String safeTitle = title == null || title.isBlank() ? "Markdown Preview" : title;
        Font safeFont = font == null ? new Font(Font.DIALOG, Font.PLAIN, 13) : font;
        Color safeBackground = background == null ? Color.WHITE : background;
        Color safeForeground = foreground == null ? Color.BLACK : foreground;
        String prepared = prepare(markdown == null ? "" : markdown, assets, safeForeground);
        String body = restrictImageSources(sanitizeBody(HTML.render(PARSER.parse(prepared))), sourceFile, assets);
        return page(body, safeTitle, safeFont, safeBackground, safeForeground, 22);
    }

    /** Renders safe Markdown without creating preview assets for math or Mermaid. */
    static String renderBasic(String markdown, String title, Font font, Color background, Color foreground, File sourceFile) {
        Font safeFont = font == null ? new Font(Font.DIALOG, Font.PLAIN, 13) : font;
        Color bg = background == null ? Color.WHITE : background, fg = foreground == null ? Color.BLACK : foreground;
        String body = restrictImageSources(sanitizeBody(HTML.render(PARSER.parse(normalize(markdown == null ? "" : markdown)))), sourceFile, null);
        return page(body, title == null ? "Markdown Preview" : title, safeFont, bg, fg, 12);
    }

    private static Color blend(Color background, Color foreground, double amount) {
        return new Color((int)(background.getRed()*(1-amount)+foreground.getRed()*amount),
            (int)(background.getGreen()*(1-amount)+foreground.getGreen()*amount),
            (int)(background.getBlue()*(1-amount)+foreground.getBlue()*amount));
    }

    private static String page(String body, String title, Font font, Color bg, Color fg, int padding) {
        int size = Math.max(8,font.getSize());
        boolean dark = bg.getRed()+bg.getGreen()+bg.getBlue()<384;
        String background = colorHex(bg), foreground = colorHex(fg);
        String code = colorHex(blend(bg,fg,.07)), block = colorHex(blend(bg,fg,.035)), border = colorHex(blend(bg,fg,.18));
        StringBuilder style = new StringBuilder("body{margin:0;padding:"+padding+"px 24px;font-family:'"+escapeCss(font.getFamily())
            +"';font-size:"+size+"pt;line-height:150%;background:"+background+";color:"+foreground+";}");
        for(int level=1;level<=6;level++) {
            int heading = Math.round(size * new float[]{2f,1.5f,1.25f,1,.875f,.85f}[level-1]);
            style.append("h"+level+"{font-size:"+heading+"pt;font-weight:bold;margin-top:"+(level==1?8:24)+"px;margin-bottom:16px;"+(level<=2?"padding-bottom:8px;border-bottom:1px solid "+border+";":"")+"}")
                .append("h"+level+" code{font-family:'"+escapeCss(font.getFamily())+"';font-size:"+heading+"pt;font-weight:bold;background:"+code+";color:"+foreground+";padding:1px 3px;}");
        }
        style.append("p{margin-top:0;margin-bottom:16px;}ul{margin-top:0;margin-bottom:0;margin-left:24px;padding-left:0;}ol{margin-top:0;margin-bottom:0;margin-left:24px;padding-left:0;}li{margin-top:4px;margin-bottom:4px;}a{color:"+(dark?"#79bcff":"#0969da")+";}")
            .append("code{font-family:monospace;font-size:"+Math.round(size*.85f)+"pt;background:"+code+";color:"+foreground+";padding:1px 3px;}")
            .append("pre{padding:16px;margin-top:0;margin-bottom:16px;background:"+block+";color:"+foreground+";}")
            .append("pre code{font-size:"+Math.round(size*.85f)+"pt;background:"+block+";color:"+foreground+";padding:0;}")
            .append("blockquote{margin:10px 0;padding:4px 12px;border-left:4px solid "+border+";}")
            .append("table{border-collapse:collapse;margin:10px 0;}th,td{border:1px solid "+border+";padding:6px 8px;}th{background:"+code+";}")
            .append("hr{border-top:1px solid "+border+";}img{max-width:100%;}")
            .append(".markdown-alert{padding:10px;border-left:4px solid "+(dark?"#79bcff":"#0969da")+";background:"+code+";}")
            .append(".markdown-alert-title{font-weight:bold;margin-top:0;}")
            .append(".video-card{padding:16px;margin-top:8px;margin-bottom:16px;border:1px solid "+border+";background:"+block+";}")
            .append(".video-card-muted{padding:16px;margin-top:8px;margin-bottom:16px;border:1px solid "+border+";background:"+block+";}")
            .append(".blocked-image{font-style:italic;}.task-list-item{list-style-type:none;}");
        String[] kinds={"note","tip","important","warning","caution"};
        String[] accents=dark?new String[]{"#79bcff","#70c797","#bc9aff","#e7bd65","#ff939a"}:new String[]{"#0969da","#247847","#7952b3","#986600","#b32d3a"};
        for(int i=0;i<kinds.length;i++)style.append(".markdown-alert-"+kinds[i]+"{padding:10px;border-left:4px solid "+accents[i]+";background:"+background+";} .markdown-alert-"+kinds[i]+" .markdown-alert-title{color:"+accents[i]+";}");
        return "<!doctype html><html><head><meta charset=\"utf-8\"><title>"+escapeHtml(title)+"</title><style>"+style+"</style></head><body>"+body+"</body></html>";
    }

    private static String sanitizeBody(String rendered) {
        // Swing matches one class name, so each alert kind includes its own shared box styling
        return RAW_HTML_POLICY.sanitize(videoFallbacks(rendered))
            .replaceAll("class=\"markdown-alert\\s+(markdown-alert-(?:note|tip|important|warning|caution))\"", "class=\"$1\"");
    }

    private static String prepare(String markdown, MarkdownPreviewAssets assets, Color foreground) {
        return replaceMath(replaceFencedMedia(normalize(markdown), assets,foreground), assets, foreground);
    }

    private static String videoFallbacks(String source) {
        Matcher videos=Pattern.compile("(?is)<video\\b([^>]*?)(?:/\\s*>|>(.*?)</video\\s*>)").matcher(source);
        StringBuffer output=new StringBuffer();
        while(videos.find()){
            String target=attribute(videos.group(1),"src");
            if(target==null&&videos.group(2)!=null){
                Matcher nested=Pattern.compile("(?is)<source\\b([^>]*)>").matcher(videos.group(2));
                if(nested.find())target=attribute(nested.group(1),"src");
            }
            String safe=safeUrl(target);
            boolean muted=Pattern.compile("(?i)(?:^|\\s)muted(?:\\s|=|$)").matcher(videos.group(1)).find();
            String replacement=safe.isBlank()?"<p>Video unavailable: no supported source.</p>"
                :"<div class=\""+(muted?"video-card-muted":"video-card")+"\"><p><strong>Video</strong></p><p><a href=\""+escapeAttribute(safe)+"\">Open video</a> (opens outside the preview)</p></div>";
            videos.appendReplacement(output,Matcher.quoteReplacement(replacement));
        }
        videos.appendTail(output);return output.toString();
    }

    private static boolean closesFence(String line,String marker){
        int start=0;while(start<line.length()&&line.charAt(start)==' ')start++;
        if(start>3)return false;int end=start;
        while(end<line.length()&&line.charAt(end)==marker.charAt(0))end++;
        return end-start>=marker.length()&&line.substring(end).isBlank();
    }

    private static String replaceFencedMedia(String markdown, MarkdownPreviewAssets assets,Color foreground) {
        String[] lines = markdown.split("\\n", -1);
        StringBuilder output = new StringBuilder(markdown.length());
        for (int index = 0; index < lines.length;) {
            Matcher fence = FENCE.matcher(lines[index]);
            if (!fence.matches()) {appendLine(output, lines[index++]);continue;}
            boolean math="math".equalsIgnoreCase(fence.group(3));
            if (!math&&!"mermaid".equalsIgnoreCase(fence.group(3))) {
                String marker=fence.group(2);appendLine(output,lines[index++]);
                while(index<lines.length){String line=lines[index++];appendLine(output,line);if(closesFence(line,marker))break;}
                continue;
            }
            int start = index++;
            String marker = fence.group(2);
            StringBuilder diagram = new StringBuilder();
            while (index < lines.length && !closesFence(lines[index],marker)) {
                if (!diagram.isEmpty()) diagram.append('\n');
                diagram.append(lines[index++]);
            }
            if (index >= lines.length) {
                for (int line = start; line < lines.length; line++) appendLine(output, lines[line]);
                break;
            }
            String closeLine = lines[index++];
            try {
                appendLine(output, math?"![math]("+assets.renderMath(diagram.toString(),true,foreground)+")"
                    :"![Mermaid diagram](" + assets.renderMermaid(diagram.toString()) + ")");
            } catch (IOException|RuntimeException error) {
                appendLine(output, "> **"+(math?"Math":"Mermaid")+" preview error:** " + error.getMessage());
                appendLine(output, lines[start]);
                for (String line : diagram.toString().split("\\n", -1)) appendLine(output, line);
                appendLine(output, closeLine);
            }
        }
        return output.toString();
    }

    private static String replaceMath(String markdown, MarkdownPreviewAssets assets, Color foreground) {
        String[] lines = markdown.split("\\n", -1);
        StringBuilder output = new StringBuilder(markdown.length());
        for (int index = 0; index < lines.length;) {
            Matcher fence = FENCE.matcher(lines[index]);
            if (fence.matches()) {
                String marker = fence.group(2);
                appendLine(output, lines[index++]);
                while (index < lines.length) {
                    String line = lines[index++];
                    appendLine(output, line);
                    if (closesFence(line,marker)) break;
                }
                continue;
            }
            if(lines[index].startsWith("    ")||lines[index].startsWith("\t")){appendLine(output,lines[index++]);continue;}
            String trimmed = lines[index].trim();
            if (trimmed.startsWith("$$")) {
                int close = trimmed.indexOf("$$", 2);
                if (close > 2 && trimmed.substring(close + 2).isBlank()) {
                    appendMath(output, trimmed.substring(2, close), true, assets, foreground, lines[index++]);
                    continue;
                }
                StringBuilder formula = new StringBuilder();
                int start = index++;
                while (index < lines.length && !lines[index].trim().equals("$$")) {
                    if (!formula.isEmpty()) formula.append('\n');
                    formula.append(lines[index++]);
                }
                if (index < lines.length) {
                    index++;
                    appendMath(output, formula.toString(), true, assets, foreground, joinLines(lines, start, index));
                    continue;
                }
                appendLine(output, lines[start]);
                for (String line : formula.toString().split("\\n", -1)) appendLine(output, line);
                break;
            }
            if (trimmed.startsWith("\\[")) {
                int close = trimmed.indexOf("\\]", 2);
                if (close > 2 && trimmed.substring(close + 2).isBlank()) {
                    appendMath(output, trimmed.substring(2, close), true, assets, foreground, lines[index++]);
                    continue;
                }
                StringBuilder formula = new StringBuilder();
                int start = index++;
                while (index < lines.length && !lines[index].trim().equals("\\]")) {
                    if (!formula.isEmpty()) formula.append('\n');
                    formula.append(lines[index++]);
                }
                if (index < lines.length) {
                    index++;
                    appendMath(output, formula.toString(), true, assets, foreground, joinLines(lines, start, index));
                    continue;
                }
                appendLine(output, lines[start]);
                for (String line : formula.toString().split("\\n", -1)) appendLine(output, line);
                break;
            }
            appendLine(output, replaceInlineMath(lines[index++], assets, foreground));
        }
        return output.toString();
    }

    private static String replaceInlineMath(String line, MarkdownPreviewAssets assets, Color foreground) {
        StringBuilder output = new StringBuilder(line.length());
        for (int index = 0; index < line.length();) {
            if (line.charAt(index) == '`') {
                int count=1;while(index+count<line.length()&&line.charAt(index+count)=='`')count++;
                String marker="`".repeat(count);int end=index+count;
                while((end=line.indexOf(marker,end))>=0){
                    if((end==0||line.charAt(end-1)!='`')&&(end+count==line.length()||line.charAt(end+count)!='`'))break;
                    end+=count;
                }
                if(end>=0){output.append(line,index,end+count);index=end+count;continue;}
                output.append(marker);index+=count;continue;
            }
            if (line.startsWith("\\(", index) && !isEscaped(line,index)) {
                int end = line.indexOf("\\)", index + 2);
                if (end > index + 2) {
                    String formula = line.substring(index + 2, end);
                    String replacement = inlineMathReplacement(formula, assets, foreground);
                    if (replacement != null) {
                        output.append(replacement);
                        index = end + 2;
                        continue;
                    }
                }
            }
            if (line.charAt(index) == '$' && !isEscaped(line, index) && (index + 1 == line.length() || line.charAt(index + 1) != '$')) {
                int end = nextUnescapedDollar(line, index + 1);
                if (end > index + 1 && (end+1==line.length()||!Character.isDigit(line.charAt(end+1)))) {
                    String formula = line.substring(index + 1, end);
                    String replacement = inlineMathReplacement(formula, assets, foreground);
                    if (replacement != null) {
                        output.append(replacement);
                        index = end + 1;
                        continue;
                    }
                }
            }
            output.append(line.charAt(index++));
        }
        return output.toString();
    }

    private static String inlineMathReplacement(String formula, MarkdownPreviewAssets assets, Color foreground) {
        if (formula.isBlank() || Character.isWhitespace(formula.charAt(0)) || Character.isWhitespace(formula.charAt(formula.length() - 1))) return null;
        try {
            return "![math](" + assets.renderMath(formula, false, foreground) + ")";
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static void appendMath(StringBuilder output, String formula, boolean display, MarkdownPreviewAssets assets, Color foreground, String fallback) {
        try {
            appendLine(output, "![math](" + assets.renderMath(formula, display, foreground) + ")");
        } catch (IOException | RuntimeException error) {
            appendRaw(output, fallback);
        }
    }

    private static String restrictImageSources(String rendered, File sourceFile, MarkdownPreviewAssets assets) {
        Matcher images = IMAGE_TAG.matcher(rendered);
        StringBuffer output = new StringBuffer();
        while (images.find()) {
            String attributes = images.group(1);
            String source = attribute(attributes, "src");
            String alt = attribute(attributes, "alt");
            String width = imageDimension(attribute(attributes, "width"));
            String height = imageDimension(attribute(attributes, "height"));
            String local = resolveLocalImage(source, sourceFile);
            MarkdownPreviewAssets.RemoteImageResolution remote = local != null || assets == null ? null : assets.resolveRemoteImage(source);
            if (local == null && remote != null && remote.isAvailable()) local = remote.uri();
            String label = alt == null || alt.isBlank() ? imageLabel(source) : alt;
            String reason = remote == null ? "image unavailable: " : switch(remote.state()) {
                case PENDING -> "loading image: ";
                case DISABLED -> "remote images disabled: ";
                case FAILED -> "image failed to load: ";
                case LIMIT -> "image request limit reached: ";
                default -> "image unavailable: ";
            };
            String replacement = local == null
                ? "<span class=\"blocked-image\">[" + reason
                    + escapeHtml(label) + "]</span>"
                : "<img src=\"" + escapeAttribute(local) + "\" alt=\"" + escapeAttribute(label) + "\""
                    + (width == null ? "" : " width=\"" + width + "\"") + (height == null ? "" : " height=\"" + height + "\"") + ">";
            images.appendReplacement(output, Matcher.quoteReplacement(replacement));
        }
        images.appendTail(output);
        // Swing drops collapsible whitespace after image links; retain the author's separator
        return output.toString().replaceAll("(?is)</a>\\s+(?=<a\\b[^>]*>\\s*<img\\b)","</a>&#160;")
            .replaceAll("(?is)(<img\\b[^>]*>)\\s+(?=<img\\b)","$1&#160;");
    }

    private static String imageLabel(String source) {
        try {
            URI uri = URI.create(unescapeHtml(source));
            if(uri.getHost()!=null)return uri.getHost();
            String path=uri.getPath();
            if(path!=null&&!path.isBlank())return Path.of(path).getFileName().toString();
        } catch(RuntimeException ignored) { }
        return "image";
    }

    private static String resolveLocalImage(String source, File sourceFile) {
        if (source == null || source.isBlank()) return null;
        try {
            URI uri = new URI(unescapeHtml(source));
            Path path;
            if (uri.getScheme() == null) {
                File parent = sourceFile == null ? null : sourceFile.getAbsoluteFile().getParentFile();
                if (parent == null) return null;
                path = Path.of(parent.toURI().resolve(uri)).normalize();
            } else if ("file".equalsIgnoreCase(uri.getScheme())) {
                path = Path.of(uri);
            } else {
                return null;
            }
            return Files.isRegularFile(path) ? path.toUri().toASCIIString() : null;
        } catch (URISyntaxException | IllegalArgumentException error) {
            return null;
        }
    }

    private static String attribute(String attributes, String key) {
        Matcher matcher = ATTRIBUTE.matcher(attributes);
        while (matcher.find()) {
            if (key.equalsIgnoreCase(matcher.group(1))) return matcher.group(2);
        }
        return null;
    }

    private static String imageDimension(String value) {
        return value != null && IMAGE_DIMENSION.matcher(value).matches() ? value : null;
    }

    private static String safeUrl(String value) {
        if (value == null || value.isBlank()) return "";
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            if (scheme == null) return value;
            return switch (scheme.toLowerCase(java.util.Locale.ROOT)) {
                case "http", "https", "mailto", "file" -> value;
                default -> "";
            };
        } catch (URISyntaxException error) {
            return "";
        }
    }

    private static int nextUnescapedDollar(String line, int start) {
        for (int index = start; index < line.length(); index++) {
            if (line.charAt(index) == '$' && !isEscaped(line, index)) return index;
        }
        return -1;
    }

    private static boolean isEscaped(String text, int index) {
        int slashes = 0;
        for (int position = index - 1; position >= 0 && text.charAt(position) == '\\'; position--) slashes++;
        return (slashes & 1) == 1;
    }

    private static void appendLine(StringBuilder output, String line) {
        if (!output.isEmpty()) output.append('\n');
        output.append(line);
    }

    private static void appendRaw(StringBuilder output, String value) {
        if (!output.isEmpty()) output.append('\n');
        output.append(value);
    }

    private static String joinLines(String[] lines, int start, int endExclusive) {
        StringBuilder result = new StringBuilder();
        for (int index = start; index < endExclusive; index++) {
            if (!result.isEmpty()) result.append('\n');
            result.append(lines[index]);
        }
        return result.toString();
    }

    private static String normalize(String markdown) {
        return markdown.replace("\r\n", "\n").replace('\r', '\n');
    }

    static String escapeHtml(String value) {
        return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String unescapeHtml(String value) {
        return value.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'");
    }

    private static String escapeAttribute(String value) {
        return escapeHtml(value).replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String escapeCss(String value) {
        return value.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "").replace("\r", "");
    }

    private static String colorHex(Color color) {
        return String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
    }
}
