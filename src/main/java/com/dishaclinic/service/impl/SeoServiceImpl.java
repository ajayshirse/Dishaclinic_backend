package com.dishaclinic.service.impl;

import com.dishaclinic.entity.SeoSetting;
import com.dishaclinic.repository.SeoSettingRepository;
import com.dishaclinic.service.SeoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.IDN;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SEO Management. Everything lives in these five files (SeoController, SeoService, this class, SeoSetting, SeoSettingRepository).
 *
 * How it works
 *  - ONE database row (seo_settings, id 1) holds the saved DRAFT and the PUBLISHED copy of the whole configuration as JSON text, plus the
 *    Page SEO list (draft + published) and the last checked publish manifest.
 *  - Saving a draft never touches the published copy. Publishing checks the saved draft (robots.txt, sitemap XML, schema JSON-LD,
 *    tracking ids, page records) and only when everything is valid copies it to "published", all in one transaction.
 *  - robots.txt and sitemap.xml are written to a website folder ONLY when app.seo.web-root is set. Schema and tracking tags are never
 *    written to website pages by this backend. The "written" flags in the publish answer say exactly what really happened.
 *
 * The JSON reader/writer below is a small self-contained class (nested at the bottom), so no JSON library version matters.
 */
@Service
public class SeoServiceImpl implements SeoService {

    private static final Logger log = LoggerFactory.getLogger(SeoServiceImpl.class);

    private static final long ROW_ID = 1L;
    private static final String PLACEHOLDER_SITE = "https://www.dishaclinic.example";
    private static final String SITEMAP_NS = "http://www.sitemaps.org/schemas/sitemap/0.9";

    private static final int ROBOTS_MAX_BYTES = 512_000;          // Google ignores anything after 500 KiB
    private static final int ROBOTS_HARD_MAX_BYTES = 2_000_000;   // a draft bigger than this is refused outright
    private static final long SITEMAP_MAX_BYTES = 52_428_800L;    // 50 MB, the sitemap protocol limit
    private static final int SITEMAP_MAX_URLS = 50_000;
    private static final int SCHEMA_BLOCK_MAX_CHARS = 500_000;
    private static final int MAX_SCHEMA_PAGES = 2_000;
    private static final int MAX_BLOCKS_PER_PAGE = 50;
    private static final int MAX_PAGE_RECORDS = 2_000;
    private static final int MAX_DRAFT_CHARS = 60_000_000;

    private static final Pattern PAGE_KEY = Pattern.compile("^[A-Za-z0-9:_.\\-]{1,160}$");
    private static final Pattern HTTP_URL = Pattern.compile("^https?://[^\\s/]+\\.[^\\s/]+(/\\S*)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SITE_URL = Pattern.compile("^https?://[^\\s{}]+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]");
    private static final Pattern DIRECTIVE = Pattern.compile("^([A-Za-z-]+)\\s*:\\s*(.*)$");
    private static final Pattern ASSET_FILE = Pattern.compile("\\.(css|js|png|jpe?g|webp|svg|gif)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ASSET_WILDCARD = Pattern.compile("\\.(css|js)");
    private static final Pattern ADMIN_PATH = Pattern.compile("/(admin|login|dashboard|pages)\\b|login\\.html|/wp-admin", Pattern.CASE_INSENSITIVE);
    private static final Pattern W3C_DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}(T[\\d:.]+(Z|[+-]\\d{2}:\\d{2}))?$");
    private static final Pattern ISO_DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}(T[\\d:.]+(Z|[+-]\\d{2}:\\d{2})?)?$");
    private static final Pattern SCHEMA_CONTEXT = Pattern.compile("^https?://schema\\.org/?$");
    private static final Pattern LD_SCRIPT = Pattern.compile("^\\s*<script type=\"application/ld\\+json\">([\\s\\S]*)</script>\\s*$");
    private static final Pattern DANGEROUS_SCHEME = Pattern.compile("^\\s*(javascript|vbscript|data):", Pattern.CASE_INSENSITIVE);

    /** The identifier formats (same rules as the admin panel). */
    private static final Map<String, Pattern> TRACK_FORMAT = Map.of(
            "ga", Pattern.compile("^G-[A-Z0-9]{6,12}$"),
            "gtm", Pattern.compile("^GTM-[A-Z0-9]{4,10}$"),
            "gsc", Pattern.compile("^[A-Za-z0-9_-]{20,100}$"),
            "bing", Pattern.compile("^[A-Fa-f0-9]{16,64}$"));
    private static final Map<String, String> TRACK_FIELD = Map.of("ga", "id", "gtm", "id", "gsc", "code", "bing", "code");
    private static final Map<String, String> TRACK_LABEL = Map.of("ga", "Google Analytics", "gtm", "Google Tag Manager",
            "gsc", "Google Search Console", "bing", "Bing Webmaster Tools");
    private static final String[] TRACK_ORDER = {"gsc", "bing", "gtm", "ga"};

    private static final String[] IMPORTANT_PAGES = {"/services", "/blogs", "/about-us", "/contact-us", "/book-appointment", "/privacy-policy", "/terms-and-conditions"};
    private static final String[] ASSET_PATHS = {"/assets", "/css", "/js", "/img", "/images", "/static", "/fonts"};

    /** Properties a schema type must have (errors when missing), as in the admin panel. */
    private static final Map<String, String[]> SCHEMA_REQUIRED = Map.ofEntries(
            Map.entry("Organization", new String[]{"name"}),
            Map.entry("MedicalClinic", new String[]{"name"}),
            Map.entry("MedicalOrganization", new String[]{"name"}),
            Map.entry("LocalBusiness", new String[]{"name"}),
            Map.entry("Physician", new String[]{"name"}),
            Map.entry("WebSite", new String[]{"name", "url"}),
            Map.entry("Service", new String[]{"name", "provider"}),
            Map.entry("BlogPosting", new String[]{"headline", "author", "publisher", "datePublished"}),
            Map.entry("Article", new String[]{"headline", "author", "publisher", "datePublished"}),
            Map.entry("FAQPage", new String[]{"mainEntity"}),
            Map.entry("BreadcrumbList", new String[]{"itemListElement"}));

    /** Page SEO: the fields the admin panel edits. Any other field in a record is dropped. */
    private static final Map<String, Integer> PAGE_TEXT_LIMITS = Map.ofEntries(
            Map.entry("label", 200), Map.entry("file", 300), Map.entry("title", 300), Map.entry("desc", 600), Map.entry("robots", 120),
            Map.entry("canonical", 2048), Map.entry("ogTitle", 300), Map.entry("ogDesc", 600), Map.entry("ogImage", 2048), Map.entry("ogUrl", 2048));
    private static final Set<String> PAGE_URL_FIELDS = Set.of("canonical", "ogImage", "ogUrl");
    private static final Set<String> ROBOTS_META = Set.of("index", "noindex", "follow", "nofollow", "all", "none", "noarchive", "nosnippet", "noimageindex", "notranslate");

    private static final int PROBE_TIMEOUT_MS = 5_000;
    private static final long PROBE_TOTAL_NANOS = TimeUnit.SECONDS.toNanos(12);
    private static final int PROBE_MAX_REDIRECTS = 3;

    private final SeoSettingRepository repo;
    /** null = no website folder configured, so robots.txt and sitemap.xml are never written to disk. */
    private final Path webRoot;

    public SeoServiceImpl(SeoSettingRepository repo, @Value("${app.seo.web-root:}") String webRoot) {
        this.repo = repo;
        this.webRoot = webRoot == null || webRoot.isBlank() ? null : Path.of(webRoot.trim()).toAbsolutePath().normalize();
    }

    /* ======================================================================================================================
       /api/seo/config
       ====================================================================================================================== */

    @Override
    @Transactional
    public Map<String, Object> getConfig() {
        SeoSetting row = row();
        Map<String, Object> draft = draftOf(row);
        Map<String, Object> published = row.getPublishedJson() == null ? defaults() : merged(row.getPublishedJson());

        Map<String, Object> files = new LinkedHashMap<>();
        files.put("robots", fileInfo("robots", row, draft, published));
        files.put("sitemap", fileInfo("sitemap", row, draft, published));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("draft", draft);
        out.put("published", published);
        out.put("files", files);
        out.put("draftUpdatedAt", iso(row.getDraftUpdatedAt()));
        out.put("publishedAt", iso(row.getPublishedAt()));
        out.put("hasUnpublishedChanges", row.getPublishedJson() == null ? row.getDraftUpdatedAt() != null : !draft.equals(published));
        out.put("deployment", deploymentInfo());
        return out;
    }

    @Override
    @Transactional
    public Map<String, Object> saveDraft(Long adminId, Map<String, Object> body) {
        if (body == null) throw bad("The request body must be the draft configuration object.");
        SeoSetting row = row();
        Map<String, Object> old = draftOf(row);

        Map<String, Object> draft = asMap(merge(defaults(), body));
        requireShape(draft);
        List<String> problems = new ArrayList<>();
        checkTrackingFormat(draft, problems);
        checkSchemaShape(draft, problems);
        checkFileSizes(draft, problems);
        if (!problems.isEmpty()) throw new SeoException(HttpStatus.BAD_REQUEST, "The draft was not saved because some values are not allowed.", problems);

        String json = Json.write(draft, false, false);
        if (json.length() > MAX_DRAFT_CHARS) throw bad("The draft is too large.");

        Instant now = Instant.now();
        row.setDraftJson(json);
        row.setDraftUpdatedAt(now);
        row.setDraftUpdatedBy(adminId);
        if (!contentOf(old, "robots").equals(contentOf(draft, "robots"))) row.setRobotsUpdatedAt(now);
        if (!contentOf(old, "sitemap").equals(contentOf(draft, "sitemap"))) row.setSitemapUpdatedAt(now);
        repo.save(row);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("updatedAt", iso(now));
        out.put("savedAs", "draft");
        out.put("warnings", draftWarnings(draft));   // saving is allowed with problems; publishing is not
        return out;
    }

    @Override
    @Transactional
    public Map<String, Object> publish(Long adminId, Map<String, Object> body) {
        SeoSetting row = row();
        if (row.getDraftUpdatedAt() == null && row.getPagesDraftJson() == null)
            throw new SeoException(HttpStatus.NOT_FOUND, "There is no saved draft to publish. Save the draft first.");

        Map<String, Object> draft = draftOf(row);
        List<String> problems = publishProblems(draft, pagesOf(row.getPagesDraftJson()));
        if (!problems.isEmpty()) throw new SeoException(HttpStatus.BAD_REQUEST, "The saved draft has problems, so nothing was published.", problems);

        List<String> warnings = new ArrayList<>();
        Map<String, Object> manifest = cleanManifest(body == null ? null : body.get("manifest"), draft, warnings);

        // From here on nothing can be refused: the published copy is replaced in one step.
        Instant now = Instant.now();
        row.setPublishedJson(Json.write(draft, false, false));
        row.setPublishedAt(now);
        row.setPublishedBy(adminId);
        if (row.getPagesDraftJson() != null) {
            row.setPagesPublishedJson(row.getPagesDraftJson());
            row.setPagesPublishedAt(now);
        }
        row.setManifestJson(Json.write(manifest, false, false));

        boolean robotsWritten = false, sitemapWritten = false;
        List<String> deployErrors = new ArrayList<>();
        if (webRoot != null) {
            String robots = contentOf(draft, "robots"), sitemap = contentOf(draft, "sitemap");
            if (!robots.isBlank()) robotsWritten = deploy("robots.txt", robots, deployErrors);
            if (!sitemap.isBlank()) sitemapWritten = deploy("sitemap.xml", sitemap, deployErrors);
            if (robotsWritten) row.setRobotsLiveAt(now);
            if (sitemapWritten) row.setSitemapLiveAt(now);
        }
        repo.save(row);

        Map<String, Object> written = new LinkedHashMap<>();
        written.put("robots", robotsWritten);
        written.put("sitemap", sitemapWritten);
        written.put("schema", false);     // this backend never edits the website's HTML pages
        written.put("tracking", false);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("publishedAt", iso(now));
        out.put("written", written);
        out.put("database", Map.of("published", true));
        out.put("deployment", deploymentInfo());
        out.put("deployErrors", deployErrors);
        out.put("warnings", warnings);
        out.put("message", "Saved as the published SEO configuration in the database. "
                + (robotsWritten || sitemapWritten ? "The files marked true in 'written' were written to the website folder."
                : "No file was written to the live website."));
        return out;
    }

    /* ======================================================================================================================
       /api/seo/files
       ====================================================================================================================== */

    @Override
    @Transactional
    public Map<String, Object> saveFile(Long adminId, String kind, Map<String, Object> body) {
        boolean robots = "robots".equals(kind);
        if (!robots && !"sitemap".equals(kind)) throw new SeoException(HttpStatus.NOT_FOUND, "Unknown file.");
        if (body == null || !(body.get("content") instanceof String)) throw bad("The body must be {\"content\": \"...\"} with the file text.");
        String content = (String) body.get("content");
        String source = body.get("source") == null ? "edited" : str(body.get("source"));
        if (!Set.of("generated", "edited", "uploaded").contains(source)) throw bad("source must be generated, edited or uploaded.");
        if (content.length() > MAX_DRAFT_CHARS) throw bad("The file is too large.");

        SeoSetting row = row();
        Map<String, Object> draft = draftOf(row);
        Map<String, Object> section = asMap(draft.get(kind));
        if (robots && body.get("authorised") instanceof Boolean a) section.put("authorised", a);

        Report r = robots ? validateRobots(content, Boolean.TRUE.equals(section.get("authorised"))) : validateSitemap(content);
        if (!r.errors.isEmpty())
            throw new SeoException(HttpStatus.BAD_REQUEST, robots ? "The robots.txt content is not valid, so it was not saved." : "The sitemap is not valid XML or not a valid sitemap, so it was not saved.", r.errors);

        Instant now = Instant.now();
        section.put("content", content);
        section.put("source", source);
        section.put("updatedAt", now.toString());
        if (!robots && body.get("opts") instanceof Map<?, ?> o && o.get("lastmod") instanceof Boolean lm) {
            Map<String, Object> opts = asMap(section.get("opts"));
            opts.put("lastmod", lm);
            section.put("opts", opts);
        }
        return storeFile(row, draft, kind, now, adminId, r.warnings);
    }

    @Override
    @Transactional
    public Map<String, Object> generateRobots(Long adminId, Map<String, Object> body) {
        String site = PLACEHOLDER_SITE;
        boolean placeholder = true;
        if (body != null && body.get("siteUrl") != null) {
            String u = str(body.get("siteUrl")).trim();
            if (!SITE_URL.matcher(u).matches() || u.length() > 2048) throw bad("siteUrl must be a full web address such as https://www.example.com.");
            site = stripSlash(u);
            placeholder = false;
        }
        String content = "User-agent: *\nAllow: /\n\nSitemap: " + site + "/sitemap.xml\n";

        SeoSetting row = row();
        Map<String, Object> draft = draftOf(row);
        Instant now = Instant.now();
        Map<String, Object> section = asMap(draft.get("robots"));
        section.put("content", content);
        section.put("source", "generated");
        section.put("updatedAt", now.toString());
        Map<String, Object> out = storeFile(row, draft, "robots", now, adminId, new ArrayList<>());
        out.put("content", content);
        out.put("source", "generated");
        out.put("placeholderDomain", placeholder);
        return out;
    }

    /** Writes the changed draft back and builds the common answer of the file endpoints. */
    private Map<String, Object> storeFile(SeoSetting row, Map<String, Object> draft, String kind, Instant now, Long adminId, List<String> warnings) {
        row.setDraftJson(Json.write(draft, false, false));
        row.setDraftUpdatedAt(now);
        row.setDraftUpdatedBy(adminId);
        if ("robots".equals(kind)) row.setRobotsUpdatedAt(now); else row.setSitemapUpdatedAt(now);
        repo.save(row);

        String site = knownSiteUrl(row);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("url", site == null ? null : site + ("robots".equals(kind) ? "/robots.txt" : "/sitemap.xml"));
        out.put("updatedAt", iso(now));
        out.put("savedAs", "draft");
        out.put("live", false);   // saving never changes the website; publish (with a web folder configured) does
        out.put("warnings", warnings);
        return out;
    }

    /* ======================================================================================================================
       /api/seo/files/probe  (SSRF-safe)
       ====================================================================================================================== */

    @Override
    public Map<String, Object> probe(Map<String, Object> body) {
        String raw = body == null ? "" : str(body.get("url")).trim();
        if (raw.isEmpty()) throw bad("url is required.");
        URI uri = probeUri(raw);
        long deadline = System.nanoTime() + PROBE_TOTAL_NANOS;

        for (int hop = 0; hop <= PROBE_MAX_REDIRECTS; hop++) {
            if (System.nanoTime() > deadline) throw new SeoException(HttpStatus.GATEWAY_TIMEOUT, "The website did not answer in time.");
            InetAddress ip = publicAddress(uri);     // every address of the host must be public; the request goes to exactly this address
            Probed p;
            try {
                p = fetchStatus(uri, ip, deadline);
            } catch (SocketTimeoutException e) {
                throw new SeoException(HttpStatus.GATEWAY_TIMEOUT, "The website did not answer in time.");
            } catch (IOException e) {
                throw new SeoException(HttpStatus.BAD_GATEWAY, "The website could not be reached: " + safeMessage(e));
            }
            boolean redirect = p.status == 301 || p.status == 302 || p.status == 303 || p.status == 307 || p.status == 308;
            if (redirect && p.location != null) {
                if (hop == PROBE_MAX_REDIRECTS) throw new SeoException(HttpStatus.BAD_GATEWAY, "Too many redirects.");
                try {
                    uri = probeUri(uri.resolve(p.location).toString());   // the next address goes through the same checks
                } catch (IllegalArgumentException e) {
                    throw new SeoException(HttpStatus.BAD_GATEWAY, "The website redirected to an invalid address.");
                }
                continue;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", p.status >= 200 && p.status < 300);
            out.put("status", p.status);
            out.put("url", uri.toString());
            out.put("redirects", hop);
            return out;
        }
        throw new SeoException(HttpStatus.BAD_GATEWAY, "Too many redirects.");
    }

    /** Only http/https, no user info, only the standard ports, no obvious local names. */
    private static URI probeUri(String raw) {
        if (raw.length() > 2048 || CONTROL_CHARS.matcher(raw).find() || raw.chars().anyMatch(Character::isWhitespace)) throw bad("The URL is not valid.");
        URI uri;
        try {
            uri = new URI(raw);
        } catch (Exception e) {
            throw bad("The URL is not valid.");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) throw bad("Only http:// and https:// URLs are allowed.");
        String host = uri.getHost();
        if (host == null || host.isEmpty()) throw bad("The URL has no host name.");
        if (uri.getUserInfo() != null) throw bad("URLs with a user name or password are not allowed.");
        int port = uri.getPort();
        if (port != -1 && port != 80 && port != 443) throw bad("Only the standard web ports (80 and 443) are allowed.");
        String h = host.toLowerCase(Locale.ROOT);
        if (h.equals("localhost") || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".internal") || h.endsWith(".localdomain") || h.endsWith(".lan"))
            throw bad("This address is not allowed.");
        for (int i = 0; i < h.length(); i++) if (h.charAt(i) > 127) throw bad("Use the ASCII (punycode) form of the host name: " + IDN.toASCII(h, IDN.ALLOW_UNASSIGNED));
        return uri;
    }

    private static InetAddress publicAddress(URI uri) {
        InetAddress[] all;
        try {
            all = InetAddress.getAllByName(uri.getHost());
        } catch (UnknownHostException e) {
            throw new SeoException(HttpStatus.BAD_GATEWAY, "The host name could not be found.");
        }
        if (all.length == 0) throw new SeoException(HttpStatus.BAD_GATEWAY, "The host name could not be found.");
        for (InetAddress a : all) if (!isPublic(a)) throw bad("This address is not allowed (private, local or internal network).");
        return all[0];
    }

    /** false for loopback, private, link-local (incl. the 169.254.169.254 cloud metadata address), carrier-grade NAT, reserved and similar ranges. */
    static boolean isPublic(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress() || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        if (b.length == 4) {
            int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF, b2 = b[2] & 0xFF;
            if (b0 == 0 || b0 >= 240) return false;                                   // 0.0.0.0/8, reserved, broadcast
            if (b0 == 100 && b1 >= 64 && b1 <= 127) return false;                     // 100.64.0.0/10 carrier-grade NAT
            if (b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2)) return false;           // 192.0.0.0/24, 192.0.2.0/24
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return false;                    // 198.18.0.0/15
            if (b0 == 198 && b1 == 51 && b2 == 100) return false;                     // 198.51.100.0/24
            if (b0 == 203 && b1 == 0 && b2 == 113) return false;                      // 203.0.113.0/24
            return true;
        }
        int b0 = b[0] & 0xFF, b1 = b[1] & 0xFF;
        if ((b0 & 0xFE) == 0xFC) return false;                                        // fc00::/7 unique local
        if (b0 == 0x20 && b1 == 0x02) return false;                                   // 2002::/16 6to4
        if (b0 == 0x20 && b1 == 0x01 && (b[2] & 0xFF) == 0x00 && (b[3] & 0xFF) == 0x00) return false;   // 2001::/32 Teredo
        if (b0 == 0x20 && b1 == 0x01 && (b[2] & 0xFF) == 0x0D && (b[3] & 0xFF) == 0xB8) return false;   // 2001:db8::/32 documentation
        if (b0 == 0x00 && b1 == 0x64 && (b[2] & 0xFF) == 0xFF && (b[3] & 0xFF) == 0x9B) return false;   // 64:ff9b::/96 NAT64
        boolean zeros = true;
        for (int i = 0; i < 12; i++) if (b[i] != 0) { zeros = false; break; }
        return !zeros;                                                                 // ::a.b.c.d (IPv4-compatible)
    }

    private record Probed(int status, String location) { }

    /** One GET request straight to the checked IP address (so a changing DNS answer cannot redirect it); only the status line and headers are read. */
    private static Probed fetchStatus(URI uri, InetAddress ip, long deadlineNanos) throws IOException {
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        int port = uri.getPort() > 0 ? uri.getPort() : (https ? 443 : 80);
        long left = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
        int timeout = (int) Math.max(1_000, Math.min(PROBE_TIMEOUT_MS, left));

        try (Socket raw = new Socket()) {
            raw.connect(new InetSocketAddress(ip, port), timeout);
            raw.setSoTimeout(timeout);
            Socket s = raw;
            if (https) {
                SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, uri.getHost(), port, true);
                SSLParameters params = ssl.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");   // the certificate must match the host name
                ssl.setSSLParameters(params);
                ssl.startHandshake();
                s = ssl;
            }
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
            String hostHeader = uri.getHost() + (uri.getPort() > 0 && uri.getPort() != (https ? 443 : 80) ? ":" + uri.getPort() : "");
            String request = "GET " + path + " HTTP/1.1\r\nHost: " + hostHeader + "\r\nUser-Agent: DISHA-CMS-SEO-Probe/1.0\r\nAccept: */*\r\nConnection: close\r\n\r\n";
            s.getOutputStream().write(request.getBytes(StandardCharsets.ISO_8859_1));
            s.getOutputStream().flush();

            InputStream in = s.getInputStream();
            String status = readLine(in);
            String[] parts = status == null ? new String[0] : status.split(" ", 3);
            if (parts.length < 2 || !parts[0].startsWith("HTTP/")) throw new IOException("the answer was not an HTTP response");
            int code;
            try {
                code = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException e) {
                throw new IOException("the answer was not an HTTP response");
            }
            String location = null;
            for (int i = 0; i < 100; i++) {
                String h = readLine(in);
                if (h == null || h.isEmpty()) break;
                if (h.regionMatches(true, 0, "location:", 0, 9)) location = h.substring(9).trim();
            }
            return new Probed(code, location);
        }
    }

    /** One header line (at most 8 KB), without the line break. null at the end of the stream. */
    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) throw new IOException("the answer has a header line that is too long");
        }
        return c == -1 && sb.length() == 0 ? null : sb.toString();
    }

    private static String safeMessage(IOException e) {
        String m = e.getMessage();
        return m == null || m.isBlank() ? e.getClass().getSimpleName() : (m.length() > 160 ? m.substring(0, 160) : m);
    }

    /* ======================================================================================================================
       /api/seo/pages  (Page SEO records: title, description, robots meta, canonical, Open Graph)
       ====================================================================================================================== */

    @Override
    @Transactional
    public Map<String, Object> listPages() {
        SeoSetting row = row();
        List<Map<String, Object>> pages = pagesOf(row.getPagesDraftJson());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> p : pages) out.add(withStatus(p));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("ok", true);
        res.put("pages", out);
        res.put("count", out.size());
        res.put("updatedAt", iso(row.getPagesUpdatedAt()));
        res.put("publishedAt", iso(row.getPagesPublishedAt()));
        res.put("hasUnpublishedChanges", row.getPagesPublishedJson() == null ? !pages.isEmpty()
                : !pages.equals(pagesOf(row.getPagesPublishedJson())));
        return res;
    }

    @Override
    @Transactional
    public Map<String, Object> getPage(String key) {
        checkKey(key);
        for (Map<String, Object> p : pagesOf(row().getPagesDraftJson()))
            if (key.equals(p.get("key"))) {
                Map<String, Object> res = new LinkedHashMap<>();
                res.put("ok", true);
                res.put("page", withStatus(p));
                return res;
            }
        throw new SeoException(HttpStatus.NOT_FOUND, "No SEO record exists for page '" + key + "'.");
    }

    @Override
    @Transactional
    public Map<String, Object> savePage(Long adminId, String key, Map<String, Object> record) {
        checkKey(key);
        if (record == null) throw bad("The request body must be the page SEO record.");
        if (record.get("key") != null && !key.equals(str(record.get("key")))) throw bad("The key in the body does not match the key in the address.");
        SeoSetting row = row();
        List<Map<String, Object>> pages = pagesOf(row.getPagesDraftJson());

        Map<String, Object> existing = null;
        for (Map<String, Object> p : pages) if (key.equals(p.get("key"))) existing = p;
        Map<String, Object> merged = new LinkedHashMap<>();
        if (existing != null) merged.putAll(existing);       // a partial update keeps the fields that were not sent
        merged.putAll(record);
        merged.put("key", key);

        List<String> errors = new ArrayList<>(), warnings = new ArrayList<>();
        Map<String, Object> clean = cleanPage(merged, errors, warnings);
        if (!errors.isEmpty()) throw new SeoException(HttpStatus.BAD_REQUEST, "The page SEO was not saved because some values are not allowed.", errors);

        if (existing == null) {
            if (pages.size() >= MAX_PAGE_RECORDS) throw bad("Too many page records.");
            pages.add(clean);
        } else {
            pages.set(pages.indexOf(existing), clean);
        }
        Instant now = Instant.now();
        row.setPagesDraftJson(Json.write(pages, false, false));
        row.setPagesUpdatedAt(now);
        repo.save(row);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("ok", true);
        res.put("page", withStatus(clean));
        res.put("updatedAt", iso(now));
        res.put("savedAs", "draft");
        res.put("created", existing == null);
        res.put("warnings", warnings);
        return res;
    }

    @Override
    @Transactional
    public Map<String, Object> savePages(Long adminId, List<Map<String, Object>> records) {
        if (records == null) throw bad("The request body must be a list of page SEO records.");
        if (records.size() > MAX_PAGE_RECORDS) throw bad("Too many page records.");
        List<Map<String, Object>> clean = new ArrayList<>();
        List<String> errors = new ArrayList<>(), warnings = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        int i = 0;
        for (Object o : records) {
            i++;
            if (!(o instanceof Map)) { errors.add("Record " + i + " is not an object."); continue; }
            List<String> e = new ArrayList<>();
            Map<String, Object> c = cleanPage(asMap(o), e, warnings);
            for (String m : e) errors.add("Record " + i + ": " + m);
            if (e.isEmpty() && !keys.add(str(c.get("key")))) errors.add("Record " + i + ": the key '" + c.get("key") + "' is used twice.");
            clean.add(c);
        }
        if (!errors.isEmpty()) throw new SeoException(HttpStatus.BAD_REQUEST, "The page SEO list was not saved because some records are not allowed.", errors);

        SeoSetting row = row();
        Instant now = Instant.now();
        row.setPagesDraftJson(Json.write(clean, false, false));
        row.setPagesUpdatedAt(now);
        repo.save(row);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("ok", true);
        res.put("count", clean.size());
        res.put("updatedAt", iso(now));
        res.put("savedAs", "draft");
        res.put("warnings", warnings);
        return res;
    }

    private static void checkKey(String key) {
        if (key == null || !PAGE_KEY.matcher(key).matches()) throw bad("The page key is not valid.");
    }

    /** Keeps only the known fields, checks them and returns the cleaned record. Problems that block saving go to errors; advice goes to warnings. */
    private Map<String, Object> cleanPage(Map<String, Object> in, List<String> errors, List<String> warnings) {
        Map<String, Object> out = new LinkedHashMap<>();
        Object key = in.get("key");
        if (!(key instanceof String) || !PAGE_KEY.matcher((String) key).matches()) {
            errors.add("key is required (letters, numbers, - _ . : only, up to 160 characters).");
            return out;
        }
        out.put("key", key);
        String k = (String) key;
        for (Map.Entry<String, Integer> f : PAGE_TEXT_LIMITS.entrySet()) {
            Object v = in.get(f.getKey());
            if (v == null) continue;
            if (!(v instanceof String)) { errors.add(k + ": " + f.getKey() + " must be text."); continue; }
            String s = ((String) v).strip();
            if (s.length() > f.getValue()) { errors.add(k + ": " + f.getKey() + " is longer than " + f.getValue() + " characters."); continue; }
            if (CONTROL_CHARS.matcher(s).find()) { errors.add(k + ": " + f.getKey() + " contains control characters."); continue; }
            if (PAGE_URL_FIELDS.contains(f.getKey()) && !s.isEmpty() && !validPageUrl(s)) {
                errors.add(k + ": " + f.getKey() + " must be a web address (https://…), a path starting with / or start with {{siteUrl}}.");
                continue;
            }
            out.put(f.getKey(), s);
        }
        Object status = in.get("status");
        if (status instanceof String s && !s.isBlank()) {
            if (s.length() > 40) errors.add(k + ": status is too long."); else out.put("status", s.strip());
        }
        String robots = str(out.get("robots"));
        if (!robots.isEmpty()) {
            Set<String> seen = new HashSet<>();
            for (String t : robots.split(",")) {
                String tok = t.strip().toLowerCase(Locale.ROOT);
                if (tok.isEmpty()) continue;
                if (!ROBOTS_META.contains(tok) && !tok.startsWith("max-snippet:") && !tok.startsWith("max-image-preview:") && !tok.startsWith("max-video-preview:") && !tok.startsWith("unavailable_after:"))
                    errors.add(k + ": robots has an unknown value '" + (tok.length() > 40 ? tok.substring(0, 40) : tok) + "'.");
                seen.add(tok);
            }
            if (seen.contains("index") && seen.contains("noindex")) errors.add(k + ": robots cannot be both index and noindex.");
            if (seen.contains("follow") && seen.contains("nofollow")) errors.add(k + ": robots cannot be both follow and nofollow.");
            if (seen.contains("noindex") || seen.contains("none")) warnings.add(k + ": this page is set to noindex, so search engines will not list it.");
        }
        String title = str(out.get("title")), desc = str(out.get("desc"));
        if (title.isEmpty()) warnings.add(k + ": the title is empty.");
        else if (title.length() < 30 || title.length() > 60) warnings.add(k + ": the title is " + title.length() + " characters; 30–60 shows best in search results.");
        if (desc.isEmpty()) warnings.add(k + ": the description is empty.");
        else if (desc.length() < 70 || desc.length() > 160) warnings.add(k + ": the description is " + desc.length() + " characters; 70–160 shows best in search results.");
        return out;
    }

    private static boolean validPageUrl(String s) {
        if (DANGEROUS_SCHEME.matcher(s).find() || s.chars().anyMatch(Character::isWhitespace)) return false;
        return s.startsWith("{{siteUrl}}") || (s.startsWith("/") && !s.startsWith("//")) || SITE_URL.matcher(s).matches();
    }

    /** The record plus its computed seoStatus: missing / warn / ok. */
    private Map<String, Object> withStatus(Map<String, Object> p) {
        Map<String, Object> o = new LinkedHashMap<>(p);
        String title = str(p.get("title")), desc = str(p.get("desc"));
        String s;
        if (title.isEmpty() || desc.isEmpty()) s = "missing";
        else if (title.length() < 30 || title.length() > 60 || desc.length() < 70 || desc.length() > 160) s = "warn";
        else s = "ok";
        o.put("seoStatus", s);
        String r = str(p.get("robots")).toLowerCase(Locale.ROOT);
        o.put("indexed", !(r.contains("noindex") || r.contains("none")));
        return o;
    }

    private List<Map<String, Object>> pagesOf(String json) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (json == null || json.isBlank()) return out;
        try {
            Object v = Json.parse(json);
            if (v instanceof List<?> l) for (Object o : l) if (o instanceof Map) out.add(asMap(o));
        } catch (IllegalArgumentException e) {
            log.warn("Stored page SEO JSON could not be read: {}", e.getMessage());
        }
        return out;
    }

    /* ======================================================================================================================
       Draft / published model
       ====================================================================================================================== */

    private SeoSetting row() {
        return repo.findById(ROW_ID).orElseGet(() -> repo.save(new SeoSetting(ROW_ID, Json.write(defaults(), false, false))));
    }

    private Map<String, Object> draftOf(SeoSetting row) {
        return merged(row.getDraftJson());
    }

    /** The saved JSON laid over the defaults (so older rows keep working when fields are added). A damaged row falls back to the defaults. */
    private Map<String, Object> merged(String json) {
        Map<String, Object> out;
        try {
            out = asMap(merge(defaults(), json == null ? null : Json.parse(json)));
        } catch (IllegalArgumentException e) {
            log.warn("Stored SEO JSON could not be read, using defaults: {}", e.getMessage());
            out = defaults();
        }
        Map<String, Object> d = defaults();
        for (String k : new String[]{"schema", "robots", "sitemap", "tracking"}) if (!(out.get(k) instanceof Map)) out.put(k, d.get(k));
        return out;
    }

    private static Map<String, Object> defaults() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("pages", new LinkedHashMap<String, Object>());

        Map<String, Object> robots = new LinkedHashMap<>();
        robots.put("content", "");
        robots.put("fileName", "robots.txt");
        robots.put("source", "none");
        robots.put("updatedAt", null);
        robots.put("authorised", false);

        Map<String, Object> sitemap = new LinkedHashMap<>();
        sitemap.put("content", "");
        sitemap.put("fileName", "sitemap.xml");
        sitemap.put("source", "none");
        sitemap.put("updatedAt", null);
        sitemap.put("opts", new LinkedHashMap<>(Map.of("lastmod", true)));

        Map<String, Object> tracking = new LinkedHashMap<>();
        for (String k : new String[]{"ga", "gsc", "bing", "gtm"}) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("enabled", false);
            t.put(TRACK_FIELD.get(k), "");
            if (k.equals("gsc") || k.equals("bing")) t.put("confirmed", false);
            t.put("updatedAt", null);
            tracking.put(k, t);
        }
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("v", 1L);
        d.put("schema", schema);
        d.put("robots", robots);
        d.put("sitemap", sitemap);
        d.put("tracking", tracking);
        return d;
    }

    /** Same rule as the admin panel's SeoStore.merge: objects merge key by key, everything else is replaced. */
    @SuppressWarnings("unchecked")
    private static Object merge(Object def, Object sv) {
        if (sv == null) return def;
        if (!(sv instanceof Map) || !(def instanceof Map)) return sv;
        Map<String, Object> o = new LinkedHashMap<>((Map<String, Object>) def);
        for (Map.Entry<String, Object> e : ((Map<String, Object>) sv).entrySet()) {
            Object dv = o.get(e.getKey());
            o.put(e.getKey(), dv instanceof Map ? merge(dv, e.getValue()) : e.getValue());
        }
        return o;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<>();
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString();
    }

    private static String contentOf(Map<String, Object> draft, String kind) {
        return str(asMap(draft.get(kind)).get("content"));
    }

    private static String iso(Instant t) {
        return t == null ? null : t.toString();
    }

    private static String stripSlash(String s) {
        String r = s;
        while (r.endsWith("/")) r = r.substring(0, r.length() - 1);
        return r;
    }

    private static SeoException bad(String message) {
        return new SeoException(HttpStatus.BAD_REQUEST, message);
    }

    private Map<String, Object> fileInfo(String kind, SeoSetting row, Map<String, Object> draft, Map<String, Object> published) {
        boolean robots = "robots".equals(kind);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("live", (robots ? row.getRobotsLiveAt() : row.getSitemapLiveAt()) != null);
        m.put("updatedAt", iso(robots ? row.getRobotsUpdatedAt() : row.getSitemapUpdatedAt()));
        m.put("liveAt", iso(robots ? row.getRobotsLiveAt() : row.getSitemapLiveAt()));
        m.put("published", !contentOf(published, kind).isBlank());
        m.put("publishedMatchesDraft", contentOf(published, kind).equals(contentOf(draft, kind)));
        return m;
    }

    private Map<String, Object> deploymentInfo() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("webRootConfigured", webRoot != null);
        m.put("robotsAndSitemapFiles", webRoot != null ? "written to the website folder on publish" : "not written (app.seo.web-root is not set)");
        m.put("schemaAndTracking", "kept in the database only; this backend does not edit website pages");
        return m;
    }

    private String knownSiteUrl(SeoSetting row) {
        try {
            if (row.getManifestJson() == null) return null;
            String u = str(asMap(Json.parse(row.getManifestJson())).get("siteUrl"));
            return u.isEmpty() || u.startsWith(PLACEHOLDER_SITE) || !SITE_URL.matcher(u).matches() ? null : stripSlash(u);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /* ======================================================================================================================
       Checks
       ====================================================================================================================== */

    private static void requireShape(Map<String, Object> draft) {
        for (String k : new String[]{"schema", "robots", "sitemap", "tracking"})
            if (!(draft.get(k) instanceof Map)) throw bad("'" + k + "' must be an object.");
        Map<String, Object> schema = asMap(draft.get("schema"));
        if (!(schema.get("pages") instanceof Map)) throw bad("schema.pages must be an object.");
        Map<String, Object> robots = asMap(draft.get("robots")), sitemap = asMap(draft.get("sitemap"));
        robots.put("fileName", "robots.txt");          // the file names are fixed on the server
        sitemap.put("fileName", "sitemap.xml");
        for (Map<String, Object> s : List.of(robots, sitemap)) {
            if (!(s.get("content") instanceof String)) throw bad("content must be text.");
            if (!(s.get("source") instanceof String) || !Set.of("none", "generated", "edited", "uploaded").contains((String) s.get("source")))
                throw bad("source must be none, generated, edited or uploaded.");
            if (s.get("updatedAt") != null && !(s.get("updatedAt") instanceof String)) throw bad("updatedAt must be text or null.");
        }
        if (!(robots.get("authorised") instanceof Boolean)) throw bad("robots.authorised must be true or false.");
        if (!(sitemap.get("opts") instanceof Map) || !(asMap(sitemap.get("opts")).get("lastmod") instanceof Boolean)) throw bad("sitemap.opts.lastmod must be true or false.");
        Map<String, Object> tr = asMap(draft.get("tracking"));
        for (String k : TRACK_ORDER) if (!(tr.get(k) instanceof Map)) throw bad("tracking." + k + " must be an object.");
        // only the known tracking providers are kept; nothing else (no script text) can be stored
        tr.keySet().retainAll(Set.of(TRACK_ORDER));
        for (String k : TRACK_ORDER) {
            Map<String, Object> t = asMap(tr.get(k));
            Map<String, Object> c = new LinkedHashMap<>();
            Object en = t.get("enabled");
            if (en != null && !(en instanceof Boolean)) throw bad("tracking." + k + ".enabled must be true or false.");
            boolean enabled = Boolean.TRUE.equals(en);
            c.put("enabled", enabled);
            Object v = t.get(TRACK_FIELD.get(k));
            if (v != null && !(v instanceof String)) throw bad("tracking." + k + "." + TRACK_FIELD.get(k) + " must be text.");
            String val = v == null ? "" : ((String) v).strip();
            if (k.equals("ga") || k.equals("gtm")) val = val.toUpperCase(Locale.ROOT);
            c.put(TRACK_FIELD.get(k), val);
            if (k.equals("gsc") || k.equals("bing")) c.put("confirmed", Boolean.TRUE.equals(t.get("confirmed")));
            if (enabled || Boolean.TRUE.equals(t.get("everEnabled"))) c.put("everEnabled", true);
            c.put("updatedAt", t.get("updatedAt") instanceof String s && s.length() <= 40 ? s : null);
            tr.put(k, c);
        }
    }

    private static void checkTrackingFormat(Map<String, Object> draft, List<String> problems) {
        Map<String, Object> tr = asMap(draft.get("tracking"));
        for (String k : TRACK_ORDER) {
            Map<String, Object> t = asMap(tr.get(k));
            String v = str(t.get(TRACK_FIELD.get(k)));
            if (!v.isEmpty() && !TRACK_FORMAT.get(k).matcher(v).matches())
                problems.add(TRACK_LABEL.get(k) + ": '" + (v.length() > 40 ? v.substring(0, 40) + "…" : v) + "' is not a valid " + (TRACK_FIELD.get(k).equals("id") ? "ID" : "verification code") + ".");
            if (Boolean.TRUE.equals(t.get("enabled")) && v.isEmpty()) problems.add(TRACK_LABEL.get(k) + " cannot be turned on without an ID or code.");
        }
    }

    private static void checkSchemaShape(Map<String, Object> draft, List<String> problems) {
        Map<String, Object> pages = asMap(asMap(draft.get("schema")).get("pages"));
        if (pages.size() > MAX_SCHEMA_PAGES) { problems.add("Too many pages in schema.pages."); return; }
        for (Map.Entry<String, Object> e : pages.entrySet()) {
            String key = e.getKey();
            if (!PAGE_KEY.matcher(key).matches()) { problems.add("Schema page key '" + (key.length() > 40 ? key.substring(0, 40) : key) + "' is not valid."); continue; }
            if (!(e.getValue() instanceof Map)) { problems.add("Schema for '" + key + "' must be an object."); continue; }
            Map<String, Object> entry = asMap(e.getValue());
            if (entry.get("enabled") != null && !(entry.get("enabled") instanceof Boolean)) problems.add("Schema for '" + key + "': enabled must be true or false.");
            Object bl = entry.get("blocks");
            if (bl == null) continue;
            if (!(bl instanceof List<?> list)) { problems.add("Schema for '" + key + "': blocks must be a list."); continue; }
            if (list.size() > MAX_BLOCKS_PER_PAGE) { problems.add("Schema for '" + key + "': at most " + MAX_BLOCKS_PER_PAGE + " blocks."); continue; }
            int i = 0;
            for (Object b : list) {
                i++;
                if (!(b instanceof Map)) { problems.add("Schema for '" + key + "' block " + i + " must be an object."); continue; }
                Object js = asMap(b).get("json");
                if (js != null && !(js instanceof String)) problems.add("Schema for '" + key + "' block " + i + ": json must be text.");
                else if (js != null && ((String) js).length() > SCHEMA_BLOCK_MAX_CHARS) problems.add("Schema for '" + key + "' block " + i + " is too large.");
                if (asMap(b).get("enabled") != null && !(asMap(b).get("enabled") instanceof Boolean)) problems.add("Schema for '" + key + "' block " + i + ": enabled must be true or false.");
            }
        }
    }

    private static void checkFileSizes(Map<String, Object> draft, List<String> problems) {
        if (contentOf(draft, "robots").getBytes(StandardCharsets.UTF_8).length > ROBOTS_HARD_MAX_BYTES) problems.add("robots.txt is too large.");
        if (contentOf(draft, "sitemap").length() > SITEMAP_MAX_BYTES / 2) problems.add("sitemap.xml is too large.");
    }

    /** Everything wrong or doubtful in a saved draft, as plain text. Saving a draft allows these; publishing does not allow the errors. */
    private List<String> draftWarnings(Map<String, Object> draft) {
        List<String> errors = new ArrayList<>(), warnings = new ArrayList<>();
        collectIssues(draft, new ArrayList<>(), errors, warnings);
        List<String> all = new ArrayList<>();
        for (String e : errors) all.add("Error: " + e);
        for (String w : warnings) all.add("Note: " + w);
        return all.size() > 100 ? new ArrayList<>(all.subList(0, 100)) : all;
    }

    private List<String> publishProblems(Map<String, Object> draft, List<Map<String, Object>> pages) {
        List<String> errors = new ArrayList<>();
        collectIssues(draft, pages, errors, new ArrayList<>());
        return errors.size() > 100 ? new ArrayList<>(errors.subList(0, 100)) : errors;
    }

    private void collectIssues(Map<String, Object> draft, List<Map<String, Object>> pages, List<String> errors, List<String> warnings) {
        String robots = contentOf(draft, "robots");
        if (!robots.isBlank()) {
            Report r = validateRobots(robots, Boolean.TRUE.equals(asMap(draft.get("robots")).get("authorised")));
            r.errors.forEach(e -> errors.add("robots.txt: " + e));
            r.warnings.forEach(w -> warnings.add("robots.txt: " + w));
        }
        String sitemap = contentOf(draft, "sitemap");
        if (!sitemap.isBlank()) {
            Report r = validateSitemap(sitemap);
            r.errors.forEach(e -> errors.add("sitemap.xml: " + e));
            r.warnings.forEach(w -> warnings.add("sitemap.xml: " + w));
        }
        checkTrackingFormat(draft, errors);
        Map<String, Object> tr = asMap(draft.get("tracking"));
        if (Boolean.TRUE.equals(asMap(tr.get("ga")).get("enabled")) && Boolean.TRUE.equals(asMap(tr.get("gtm")).get("enabled")))
            warnings.add("Google Analytics and Google Tag Manager are both on. If GA4 is also set up inside the GTM container, visits will be counted twice.");
        for (String k : new String[]{"gsc", "bing"}) {
            Map<String, Object> t = asMap(tr.get(k));
            if (Boolean.TRUE.equals(t.get("enabled")) && !Boolean.TRUE.equals(t.get("confirmed"))) warnings.add(TRACK_LABEL.get(k) + ": verification is not confirmed yet.");
        }

        Map<String, Object> sp = asMap(asMap(draft.get("schema")).get("pages"));
        for (Map.Entry<String, Object> e : sp.entrySet()) {
            Map<String, Object> entry = asMap(e.getValue());
            if (Boolean.FALSE.equals(entry.get("enabled")) || !(entry.get("blocks") instanceof List<?> list)) continue;
            Map<String, Integer> typeCount = new HashMap<>();
            Map<String, Integer> sigCount = new HashMap<>();
            int i = 0;
            for (Object b : list) {
                i++;
                Map<String, Object> blk = asMap(b);
                if (Boolean.FALSE.equals(blk.get("enabled"))) continue;
                Report r = new Report();
                Block parsed = schemaBlock(str(blk.get("json")), r);
                r.errors.forEach(x -> errors.add("Schema " + e.getKey() + " block " + (list.indexOf(b) + 1) + ": " + x));
                r.warnings.forEach(x -> warnings.add("Schema " + e.getKey() + " block " + (list.indexOf(b) + 1) + ": " + x));
                if (parsed == null) continue;
                for (String t : parsed.types) typeCount.merge(t, 1, Integer::sum);
                sigCount.merge(Json.write(parsed.obj, false, false), 1, Integer::sum);
            }
            typeCount.forEach((t, n) -> { if (n > 1) errors.add("Schema " + e.getKey() + ": " + n + " enabled blocks of type " + t + " on one page."); });
            sigCount.forEach((s, n) -> { if (n > 1) errors.add("Schema " + e.getKey() + ": two enabled blocks are identical."); });
        }
        for (Map<String, Object> p : pages) {
            List<String> pe = new ArrayList<>();
            cleanPage(p, pe, new ArrayList<>());
            pe.forEach(x -> errors.add("Page SEO " + x));
        }
    }

    /* ---------- schema (JSON-LD) ---------- */

    private record Block(Map<String, Object> obj, List<String> types) { }

    private static Block schemaBlock(String text, Report r) {
        if (text.isBlank()) { r.errors.add("the JSON-LD is empty."); return null; }
        if (text.length() > SCHEMA_BLOCK_MAX_CHARS) { r.errors.add("the JSON-LD is too large."); return null; }
        if (LD_SCRIPT.matcher(text).matches() || text.stripLeading().toLowerCase(Locale.ROOT).startsWith("<script")) {
            r.errors.add("paste only the JSON, without the <script> tag; the website adds the tag.");
            return null;
        }
        Object v;
        try {
            v = Json.parse(text);
        } catch (IllegalArgumentException e) {
            r.errors.add("not valid JSON: " + e.getMessage());
            return null;
        }
        if (!(v instanceof Map)) { r.errors.add("the JSON-LD must be one object { … }. Use a separate block for each item."); return null; }
        Map<String, Object> o = asMap(v);
        Object ctx = o.get("@context");
        if (!(ctx instanceof String) || !SCHEMA_CONTEXT.matcher((String) ctx).matches()) r.errors.add("@context must be \"https://schema.org\".");
        List<String> types = new ArrayList<>();
        Object t = o.get("@type");
        if (t instanceof String s && !s.isBlank()) types.add(s.strip());
        else if (t instanceof List<?> l && !l.isEmpty()) { for (Object x : l) if (x instanceof String s2 && !s2.isBlank()) types.add(s2.strip()); }
        if (types.isEmpty()) { r.errors.add("@type is required."); return new Block(o, types); }
        for (String type : types) {
            String[] req = SCHEMA_REQUIRED.get(type);
            if (req == null) continue;
            for (String prop : req) if (isEmpty(o.get(prop))) r.errors.add(type + " needs '" + prop + "'.");
        }
        scanSchema(o, r, 0);
        return new Block(o, types);
    }

    private static boolean isEmpty(Object v) {
        return v == null || (v instanceof String s && s.isBlank()) || (v instanceof Collection<?> c && c.isEmpty()) || (v instanceof Map<?, ?> m && m.isEmpty());
    }

    private static final Set<String> DATE_KEYS = Set.of("datePublished", "dateModified", "dateCreated", "uploadDate");

    private static void scanSchema(Object node, Report r, int depth) {
        if (depth > 40) return;
        if (node instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                String k = String.valueOf(e.getKey());
                Object v = e.getValue();
                if (DATE_KEYS.contains(k) && v instanceof String s && !s.contains("{{") && !ISO_DATE.matcher(s).matches()) r.errors.add(k + " '" + (s.length() > 40 ? s.substring(0, 40) : s) + "' is not a valid date (use YYYY-MM-DD).");
                scanSchema(v, r, depth + 1);
            }
        } else if (node instanceof List<?> l) {
            for (Object o : l) scanSchema(o, r, depth + 1);
        } else if (node instanceof String s && DANGEROUS_SCHEME.matcher(s).find()) {
            r.errors.add("a value starts with javascript:, vbscript: or data:, which is not allowed.");
        }
    }

    /* ---------- tracking snippets (built by the server from a checked id; no free text is ever stored) ---------- */

    private static String xmlEsc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String[] snippet(String k, String v) {
        String e = xmlEsc(v);
        switch (k) {
            case "ga":
                return new String[]{"<script async src=\"https://www.googletagmanager.com/gtag/js?id=" + e + "\"></script>\n<script>\nwindow.dataLayer = window.dataLayer || [];\nfunction gtag(){dataLayer.push(arguments);}\ngtag('js', new Date());\ngtag('config', '" + e + "');\n</script>", ""};
            case "gtm":
                return new String[]{"<script>(function(w,d,s,l,i){w[l]=w[l]||[];w[l].push({'gtm.start':\nnew Date().getTime(),event:'gtm.js'});var f=d.getElementsByTagName(s)[0],\nj=d.createElement(s),dl=l!='dataLayer'?'&l='+l:'';j.async=true;j.src=\n'https://www.googletagmanager.com/gtm.js?id='+i+dl;f.parentNode.insertBefore(j,f);\n})(window,document,'script','dataLayer','" + e + "');</script>",
                        "<noscript><iframe src=\"https://www.googletagmanager.com/ns.html?id=" + e + "\" height=\"0\" width=\"0\" style=\"display:none;visibility:hidden\"></iframe></noscript>"};
            case "gsc":
                return new String[]{"<meta name=\"google-site-verification\" content=\"" + e + "\">", ""};
            default:
                return new String[]{"<meta name=\"msvalidate.01\" content=\"" + e + "\">", ""};
        }
    }

    /** The publish manifest as the SERVER builds it from the saved draft; whatever the browser sent is only compared against it. */
    private Map<String, Object> cleanManifest(Object sent, Map<String, Object> draft, List<String> warnings) {
        List<Map<String, Object>> head = new ArrayList<>(), body = new ArrayList<>();
        Map<String, Object> tr = asMap(draft.get("tracking"));
        for (String k : TRACK_ORDER) {
            Map<String, Object> t = asMap(tr.get(k));
            String v = str(t.get(TRACK_FIELD.get(k)));
            if (!Boolean.TRUE.equals(t.get("enabled")) || !TRACK_FORMAT.get(k).matcher(v).matches()) continue;
            String[] s = snippet(k, v);
            head.add(new LinkedHashMap<>(Map.of("id", k + ":" + v, "html", s[0])));
            if (!s[1].isEmpty()) body.add(new LinkedHashMap<>(Map.of("id", k + ":" + v, "html", s[1])));
        }
        Map<String, Object> schema = new LinkedHashMap<>();
        Map<String, Object> sp = asMap(asMap(draft.get("schema")).get("pages"));
        for (Map.Entry<String, Object> e : sp.entrySet()) {
            Map<String, Object> entry = asMap(e.getValue());
            if (Boolean.FALSE.equals(entry.get("enabled")) || !(entry.get("blocks") instanceof List<?> list)) continue;
            List<String> blocks = new ArrayList<>();
            for (Object b : list) {
                if (Boolean.FALSE.equals(asMap(b).get("enabled"))) continue;
                Block parsed = schemaBlock(str(asMap(b).get("json")), new Report());
                if (parsed != null) blocks.add(Json.write(parsed.obj, false, true));
            }
            if (!blocks.isEmpty()) schema.put(e.getKey(), blocks);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("version", 1L);
        m.put("builtAt", Instant.now().toString());
        m.put("siteUrl", null);
        m.put("tracking", new LinkedHashMap<>(Map.of("head", head, "bodyStart", body)));
        m.put("schema", schema);
        m.put("robotsBytes", contentOf(draft, "robots").getBytes(StandardCharsets.UTF_8).length);
        m.put("sitemapBytes", contentOf(draft, "sitemap").getBytes(StandardCharsets.UTF_8).length);

        if (sent instanceof Map<?, ?>) {
            Map<String, Object> s = asMap(sent);
            String site = str(s.get("siteUrl")).strip();
            if (!site.isEmpty() && site.length() <= 2048 && SITE_URL.matcher(site).matches() && !DANGEROUS_SCHEME.matcher(site).find()) m.put("siteUrl", stripSlash(site));
            else if (!site.isEmpty()) warnings.add("The siteUrl in the manifest was ignored because it is not a valid web address.");
            if (!contentOf(draft, "robots").equals(str(asMap(s.get("robots")).get("content"))) && s.get("robots") != null)
                warnings.add("The robots.txt in the manifest differs from the saved draft. The saved draft was used.");
            if (!contentOf(draft, "sitemap").equals(str(asMap(s.get("sitemap")).get("content"))) && s.get("sitemap") != null)
                warnings.add("The sitemap.xml in the manifest differs from the saved draft. The saved draft was used.");
            Object th = asMap(s.get("tracking")).get("head");
            if (th instanceof List<?> l && l.size() != head.size()) warnings.add("The tracking tags in the manifest differ from the saved draft. The saved draft was used.");
        }
        return m;
    }

    /* ---------- robots.txt ---------- */

    private static final class Report {
        final List<String> errors = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
    }

    private static Report validateRobots(String content, boolean authorised) {
        Report r = new Report();
        int bytes = content.getBytes(StandardCharsets.UTF_8).length;
        if (content.isBlank()) { r.errors.add("The file is empty."); return r; }
        if (bytes > ROBOTS_HARD_MAX_BYTES) { r.errors.add("The file is too large."); return r; }
        if (bytes > ROBOTS_MAX_BYTES) r.warnings.add("Search engines only read the first 500 KB of robots.txt.");
        if (CONTROL_CHARS.matcher(content).find()) r.errors.add("The file contains control characters.");

        boolean sawAgent = false, sawSitemap = false, inRules = false;
        List<String> agents = new ArrayList<>();
        List<String[]> disallows = new ArrayList<>(), allows = new ArrayList<>();   // {path, line}
        List<List<String>> groupAgents = new ArrayList<>();
        List<List<String[]>> groupDis = new ArrayList<>(), groupAllow = new ArrayList<>();

        String[] lines = content.split("\r\n|\r|\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            int hash = line.indexOf('#');
            if (hash >= 0) line = line.substring(0, hash);
            line = line.strip();
            if (line.isEmpty()) continue;
            int n = i + 1;
            Matcher m = DIRECTIVE.matcher(line);
            if (!m.matches()) { r.errors.add("Line " + n + ": this is not a valid directive (expected 'Name: value')."); continue; }
            String name = m.group(1).toLowerCase(Locale.ROOT), val = m.group(2).strip();
            switch (name) {
                case "user-agent" -> {
                    if (val.isEmpty()) { r.errors.add("Line " + n + ": User-agent needs a value."); break; }
                    if (inRules || groupAgents.isEmpty()) {
                        groupAgents.add(new ArrayList<>()); groupDis.add(new ArrayList<>()); groupAllow.add(new ArrayList<>());
                        inRules = false;
                    }
                    groupAgents.get(groupAgents.size() - 1).add(val.toLowerCase(Locale.ROOT));
                    sawAgent = true;
                }
                case "allow", "disallow" -> {
                    if (!sawAgent) { r.errors.add("Line " + n + ": " + m.group(1) + " must come after a User-agent line."); break; }
                    inRules = true;
                    if (!val.isEmpty() && !val.startsWith("/") && !val.startsWith("*")) { r.errors.add("Line " + n + ": the path must start with / or *."); break; }
                    String[] rule = {val, String.valueOf(n)};
                    if (name.equals("allow")) groupAllow.get(groupAllow.size() - 1).add(rule); else groupDis.get(groupDis.size() - 1).add(rule);
                }
                case "sitemap" -> {
                    sawSitemap = true;
                    if (!HTTP_URL.matcher(val).matches()) r.errors.add("Line " + n + ": Sitemap must be a full web address (https://…).");
                    else if (val.startsWith(PLACEHOLDER_SITE)) r.warnings.add("Line " + n + ": the Sitemap address uses the placeholder domain. Replace it with the real domain before going live.");
                }
                case "crawl-delay" -> {
                    if (!val.matches("\\d{1,3}(\\.\\d+)?")) r.errors.add("Line " + n + ": Crawl-delay must be a number.");
                    else r.warnings.add("Line " + n + ": Google ignores Crawl-delay.");
                }
                case "host" -> r.warnings.add("Line " + n + ": Host is not used by Google.");
                default -> r.warnings.add("Line " + n + ": '" + (m.group(1).length() > 30 ? m.group(1).substring(0, 30) : m.group(1)) + "' is not a standard robots.txt directive.");
            }
        }
        if (!sawAgent) r.errors.add("There is no User-agent line.");
        if (!sawSitemap) r.warnings.add("There is no Sitemap line. Add one so search engines find sitemap.xml.");

        for (int g = 0; g < groupAgents.size(); g++) {
            List<String> ua = groupAgents.get(g);
            boolean everyone = ua.contains("*") || ua.contains("googlebot");
            if (!everyone) continue;
            List<String[]> allow = groupAllow.get(g);
            boolean allowsRoot = allow.stream().anyMatch(a -> a[0].equals("/"));
            for (String[] d : groupDis.get(g)) {
                String p = d[0].replace("*", "").replace("$", "");
                String where = "Line " + d[1] + ": ";
                if (d[0].equals("/") && !allowsRoot) {
                    (authorised ? r.warnings : r.errors).add(where + "'Disallow: /' blocks the entire website from search engines." + (authorised ? "" : " Tick the confirmation box only if this is intended."));
                    continue;
                }
                if (p.isEmpty()) continue;
                for (String imp : IMPORTANT_PAGES) {
                    if (!imp.startsWith(p) && !p.equals(imp)) continue;
                    boolean reallowed = allow.stream().anyMatch(a -> imp.startsWith(a[0]) && a[0].length() >= p.length());
                    if (!reallowed) {
                        (authorised ? r.warnings : r.errors).add(where + "this rule blocks an important page (" + imp + "). Service and blog pages must stay crawlable.");
                        break;
                    }
                }
                boolean asset = false;
                for (String a : ASSET_PATHS) if (p.equals(a) || p.startsWith(a + "/")) asset = true;
                if (asset || (d[0].contains("*") && ASSET_WILDCARD.matcher(d[0]).find()) || ASSET_FILE.matcher(p).find())
                    r.warnings.add(where + "blocking CSS, JavaScript or images can stop Google from showing the page correctly.");
            }
        }
        return r;
    }

    /* ---------- sitemap.xml ---------- */

    private static Report validateSitemap(String content) {
        Report r = new Report();
        if (content.isBlank()) { r.errors.add("The file is empty."); return r; }
        if (content.length() > SITEMAP_MAX_BYTES) { r.errors.add("The file is larger than the 50 MB sitemap limit."); return r; }
        Document doc;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            f.setNamespaceAware(true);
            try {
                f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
                f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            } catch (IllegalArgumentException ignored) { /* attribute not supported by this parser; the DOCTYPE ban already covers it */ }
            DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
            doc = b.parse(new InputSource(new StringReader((int) content.charAt(0) == 0xFEFF ? content.substring(1) : content)));
        } catch (Exception e) {
            String m = e.getMessage() == null ? "" : e.getMessage().replaceAll("\\s+", " ");
            r.errors.add(m.contains("DOCTYPE") ? "DOCTYPE declarations are not allowed in a sitemap." : "The file is not well-formed XML" + (m.isEmpty() ? "." : ": " + (m.length() > 160 ? m.substring(0, 160) : m)));
            return r;
        }
        Element root = doc.getDocumentElement();
        String rootName = root.getLocalName() == null ? root.getNodeName() : root.getLocalName();
        boolean index = rootName.equals("sitemapindex");
        if (!rootName.equals("urlset") && !index) { r.errors.add("The root element must be <urlset> (or <sitemapindex>), not <" + rootName + ">."); return r; }
        if (!SITEMAP_NS.equals(root.getNamespaceURI())) r.errors.add("The root element must declare xmlns=\"" + SITEMAP_NS + "\".");

        String entry = index ? "sitemap" : "url";
        NodeList kids = root.getChildNodes();
        Set<String> seen = new HashSet<>();
        Set<String> hosts = new HashSet<>();
        int count = 0;
        boolean placeholder = false;
        for (int i = 0; i < kids.getLength(); i++) {
            Node n = kids.item(i);
            if (n.getNodeType() != Node.ELEMENT_NODE) continue;
            String ln = n.getLocalName() == null ? n.getNodeName() : n.getLocalName();
            if (!ln.equals(entry)) { r.errors.add("Unexpected element <" + ln + "> inside <" + rootName + ">."); continue; }
            count++;
            if (count > SITEMAP_MAX_URLS) { if (count == SITEMAP_MAX_URLS + 1) r.errors.add("A sitemap can hold at most 50,000 entries."); continue; }
            String loc = null, lastmod = null, changefreq = null, priority = null;
            NodeList parts = n.getChildNodes();
            for (int j = 0; j < parts.getLength(); j++) {
                Node c = parts.item(j);
                if (c.getNodeType() != Node.ELEMENT_NODE) continue;
                String cn = c.getLocalName() == null ? c.getNodeName() : c.getLocalName();
                String txt = c.getTextContent() == null ? "" : c.getTextContent().strip();
                switch (cn) {
                    case "loc" -> loc = txt;
                    case "lastmod" -> lastmod = txt;
                    case "changefreq" -> changefreq = txt;
                    case "priority" -> priority = txt;
                    default -> { }
                }
            }
            String label = "Entry " + count + ": ";
            if (loc == null || loc.isEmpty()) { r.errors.add(label + "<loc> is missing."); continue; }
            if (loc.length() > 2048) r.errors.add(label + "<loc> is longer than 2048 characters.");
            else if (!HTTP_URL.matcher(loc).matches()) r.errors.add(label + "<loc> must be a full web address (https://…): " + (loc.length() > 60 ? loc.substring(0, 60) : loc));
            else {
                try { hosts.add(URI.create(loc).getHost()); } catch (IllegalArgumentException ex) { r.errors.add(label + "<loc> is not a valid address."); }
                if (loc.startsWith(PLACEHOLDER_SITE)) placeholder = true;
                if (!seen.add(loc)) r.warnings.add(label + "this address is listed more than once.");
            }
            if (lastmod != null && !W3C_DATE.matcher(lastmod).matches()) r.errors.add(label + "<lastmod> must be a W3C date such as 2026-12-07.");
            else if (lastmod != null && lastmod.length() >= 10) {
                try { LocalDate.parse(lastmod.substring(0, 10)); } catch (Exception ex) { r.errors.add(label + "<lastmod> is not a real date."); }
            }
            if (!index) {
                if (changefreq != null && !Set.of("always", "hourly", "daily", "weekly", "monthly", "yearly", "never").contains(changefreq)) r.warnings.add(label + "<changefreq> has an unknown value.");
                if (priority != null) {
                    try {
                        double p = Double.parseDouble(priority);
                        if (p < 0 || p > 1) r.warnings.add(label + "<priority> must be between 0.0 and 1.0.");
                    } catch (NumberFormatException ex) { r.warnings.add(label + "<priority> must be a number."); }
                }
            }
        }
        if (count == 0) r.warnings.add("The sitemap has no entries.");
        if (hosts.size() > 1) r.warnings.add("The sitemap lists addresses from more than one host name.");
        if (placeholder) r.warnings.add("The sitemap uses the placeholder domain. Replace it with the real domain before going live.");
        return r;
    }

    /* ---------- optional writing of robots.txt / sitemap.xml to the website folder ---------- */

    private boolean deploy(String fileName, String content, List<String> errors) {
        try {
            if (!Files.isDirectory(webRoot)) { errors.add(fileName + ": the website folder does not exist or is not a folder."); return false; }
            Path target = webRoot.resolve(fileName).normalize();
            if (!webRoot.equals(target.getParent())) { errors.add(fileName + ": the target path is not allowed."); return false; }
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            Path tmp = Files.createTempFile(webRoot, fileName + ".", ".tmp");
            try {
                Files.write(tmp, bytes);
                if (Files.exists(target)) Files.copy(target, webRoot.resolve(fileName + ".bak"), StandardCopyOption.REPLACE_EXISTING);
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
            if (!java.util.Arrays.equals(Files.readAllBytes(target), bytes)) { errors.add(fileName + ": the file was written but reading it back did not match."); return false; }
            return true;
        } catch (IOException | RuntimeException e) {
            log.error("SEO: could not write {} to the website folder", fileName, e);
            errors.add(fileName + ": it could not be written to the website folder.");
            return false;
        }
    }

    /* ======================================================================================================================
       Minimal strict JSON reader / writer (no library, so no version differences)
       ====================================================================================================================== */

    static final class Json {
        private static final Pattern NUMBER = Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?");
        private static final int MAX_DEPTH = 64;

        private final String s;
        private int p;

        private Json(String s) { this.s = s; }

        /** Returns Map / List / String / Long / Double / Boolean / null. Throws IllegalArgumentException with a short reason. */
        static Object parse(String text) {
            if (text == null) throw new IllegalArgumentException("empty text");
            Json j = new Json(text);
            j.ws();
            Object v = j.value(0);
            j.ws();
            if (j.p != j.s.length()) throw j.fail("unexpected text after the end");
            return v;
        }

        private IllegalArgumentException fail(String why) {
            int line = 1, col = 1;
            for (int i = 0; i < Math.min(p, s.length()); i++) { if (s.charAt(i) == '\n') { line++; col = 1; } else col++; }
            return new IllegalArgumentException(why + " (line " + line + ", column " + col + ")");
        }

        private void ws() {
            while (p < s.length()) {
                char c = s.charAt(p);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') p++; else break;
            }
        }

        private Object value(int depth) {
            if (depth > MAX_DEPTH) throw fail("nested too deeply");
            if (p >= s.length()) throw fail("unexpected end");
            char c = s.charAt(p);
            switch (c) {
                case '{': return object(depth);
                case '[': return array(depth);
                case '"': return string();
                case 't': return literal("true", Boolean.TRUE);
                case 'f': return literal("false", Boolean.FALSE);
                case 'n': return literal("null", null);
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) return number();
                    throw fail("unexpected character '" + c + "'");
            }
        }

        private Object literal(String word, Object v) {
            if (!s.startsWith(word, p)) throw fail("invalid value");
            p += word.length();
            return v;
        }

        private Object number() {
            int st = p;
            while (p < s.length() && "+-.0123456789eE".indexOf(s.charAt(p)) >= 0) p++;
            String t = s.substring(st, p);
            if (!NUMBER.matcher(t).matches()) { p = st; throw fail("invalid number"); }
            if (t.indexOf('.') < 0 && t.indexOf('e') < 0 && t.indexOf('E') < 0 && t.length() <= 18) return Long.parseLong(t);
            double d = Double.parseDouble(t);
            if (Double.isInfinite(d) || Double.isNaN(d)) { p = st; throw fail("number out of range"); }
            return d;
        }

        private String string() {
            p++;
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (p >= s.length()) throw fail("unterminated string");
                char c = s.charAt(p++);
                if (c == '"') return sb.toString();
                if (c < 0x20) { p--; throw fail("control character in string"); }
                if (c != '\\') { sb.append(c); continue; }
                if (p >= s.length()) throw fail("unterminated string");
                char e = s.charAt(p++);
                switch (e) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        if (p + 4 > s.length()) throw fail("bad \\u escape");
                        try {
                            String hex = s.substring(p, p + 4);
                            if (!hex.matches("[0-9a-fA-F]{4}")) throw new NumberFormatException();
                            sb.append((char) Integer.parseInt(hex, 16));
                        } catch (NumberFormatException ex) { throw fail("bad \\u escape"); }
                        p += 4;
                        break;
                    default: p--; throw fail("bad escape");
                }
            }
        }

        private Object array(int depth) {
            p++;
            List<Object> list = new ArrayList<>();
            ws();
            if (p < s.length() && s.charAt(p) == ']') { p++; return list; }
            while (true) {
                ws();
                list.add(value(depth + 1));
                ws();
                if (p >= s.length()) throw fail("unterminated array");
                char c = s.charAt(p++);
                if (c == ']') return list;
                if (c != ',') { p--; throw fail("expected , or ]"); }
            }
        }

        private Object object(int depth) {
            p++;
            Map<String, Object> map = new LinkedHashMap<>();
            ws();
            if (p < s.length() && s.charAt(p) == '}') { p++; return map; }
            while (true) {
                ws();
                if (p >= s.length() || s.charAt(p) != '"') throw fail("expected a property name in quotes");
                String k = string();
                ws();
                if (p >= s.length() || s.charAt(p) != ':') throw fail("expected :");
                p++;
                ws();
                map.put(k, value(depth + 1));
                ws();
                if (p >= s.length()) throw fail("unterminated object");
                char c = s.charAt(p++);
                if (c == '}') return map;
                if (c != ',') { p--; throw fail("expected , or }"); }
            }
        }

        /** pretty = 2-space indent. scriptSafe = also escape < > & and U+2028/2029, so the text can sit inside a <script> tag. */
        static String write(Object v, boolean pretty, boolean scriptSafe) {
            StringBuilder sb = new StringBuilder();
            put(sb, v, pretty, scriptSafe, 0);
            return sb.toString();
        }

        private static void indent(StringBuilder sb, int n) {
            sb.append('\n');
            for (int i = 0; i < n; i++) sb.append("  ");
        }

        private static void put(StringBuilder sb, Object v, boolean pretty, boolean safe, int lvl) {
            if (v == null) { sb.append("null"); return; }
            if (v instanceof String str) { quote(sb, str, safe); return; }
            if (v instanceof Boolean) { sb.append(v); return; }
            if (v instanceof Double || v instanceof Float) {
                double d = ((Number) v).doubleValue();
                if (Double.isNaN(d) || Double.isInfinite(d)) sb.append("null");
                else if (d == Math.rint(d) && Math.abs(d) < 1e15) sb.append((long) d);
                else sb.append(d);
                return;
            }
            if (v instanceof Number) { sb.append(v); return; }
            if (v instanceof Map<?, ?> m) {
                if (m.isEmpty()) { sb.append("{}"); return; }
                sb.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    if (!first) sb.append(',');
                    first = false;
                    if (pretty) indent(sb, lvl + 1);
                    quote(sb, String.valueOf(e.getKey()), safe);
                    sb.append(pretty ? ": " : ":");
                    put(sb, e.getValue(), pretty, safe, lvl + 1);
                }
                if (pretty) indent(sb, lvl);
                sb.append('}');
                return;
            }
            if (v instanceof Collection<?> c) {
                if (c.isEmpty()) { sb.append("[]"); return; }
                sb.append('[');
                boolean first = true;
                for (Object o : c) {
                    if (!first) sb.append(',');
                    first = false;
                    if (pretty) indent(sb, lvl + 1);
                    put(sb, o, pretty, safe, lvl + 1);
                }
                if (pretty) indent(sb, lvl);
                sb.append(']');
                return;
            }
            quote(sb, v.toString(), safe);
        }

        private static void quote(StringBuilder sb, String str, boolean safe) {
            sb.append('"');
            for (int i = 0; i < str.length(); i++) {
                char c = str.charAt(i);
                switch (c) {
                    case '"': sb.append("\\\""); break;
                    case '\\': sb.append("\\\\"); break;
                    case '\b': sb.append("\\b"); break;
                    case '\f': sb.append("\\f"); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default:
                        if (c < 0x20 || (safe && (c == '<' || c == '>' || c == '&' || (int) c == 0x2028 || (int) c == 0x2029))) sb.append(String.format("\\u%04x", (int) c));
                        else sb.append(c);
                }
            }
            sb.append('"');
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> publishedPages() {
        return repo.findById(ROW_ID).map(r -> pagesOf(r.getPagesPublishedJson())).orElseGet(ArrayList::new);
    }
}
