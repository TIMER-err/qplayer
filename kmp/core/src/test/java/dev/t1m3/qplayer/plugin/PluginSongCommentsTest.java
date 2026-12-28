package dev.t1m3.qplayer.plugin;

import dev.t1m3.qplayer.media.MediaId;
import dev.t1m3.qplayer.media.SongComment;
import dev.t1m3.qplayer.media.SongCommentPage;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class PluginSongCommentsTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private SongCommentPage parseCommentPage(Object raw) throws Exception {
        return parseCommentPage(raw, Collections.emptyList());
    }

    private SongCommentPage parseCommentPage(Object raw, List<String> allowedDomains) throws Exception {
        CorePluginHostApi hostApi = new CorePluginHostApi(
                temp.newFolder().toPath(),
                new PluginCredentialVault());
        if (!allowedDomains.isEmpty()) {
            PluginManifest manifest = new PluginManifest();
            manifest.schemaVersion = 1;
            manifest.id = "netease";
            manifest.name = "Netease";
            manifest.version = "1.0.0";
            manifest.apiVersion = "1.0";
            manifest.capabilities = Collections.singletonList("songComments");
            manifest.permissions = List.of("network", "clearTextNetwork", "localNetwork");
            manifest.networkDomains = new ArrayList<>(allowedDomains);
            hostApi.register(manifest);
        }
        PluginProviderService service = new PluginProviderService(null, hostApi);
        Method parse = PluginProviderService.class.getDeclaredMethod(
                "parseCommentPage", String.class, Object.class);
        parse.setAccessible(true);
        try {
            return (SongCommentPage) parse.invoke(service, "netease", raw);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
            throw e;
        }
    }

    private static Map<String, Object> commentItem(String id, String author, String content) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", id);
        item.put("author", author);
        item.put("content", content);
        return item;
    }

    @Test
    public void capabilityWireNameRoundTrips() {
        assertEquals("songComments", ProviderCapability.SONG_COMMENTS.wireName());
        assertEquals(ProviderCapability.SONG_COMMENTS,
                ProviderCapability.fromWireName("songComments"));
        assertEquals("songCommentReplies", ProviderCapability.SONG_COMMENT_REPLIES.wireName());
        assertEquals(ProviderCapability.SONG_COMMENT_REPLIES,
                ProviderCapability.fromWireName("songCommentReplies"));
    }

    @Test
    public void songCommentsRejectsNonSongMediaId() {
        PluginProviderService service = new PluginProviderService(null, null);
        assertThrows(IllegalArgumentException.class, () ->
                service.songComments(MediaId.parse("netease:playlist:9"), "hot", "", 20));
    }

    @Test
    public void parsesCommentsRepliesMetadataAndFiltersAvatarUrls() throws Exception {
        long ts = 1700000000000L;
        Map<String, Object> first = commentItem("c1", "Alice", "Great melody");
        first.put("avatarUrl", "https://untrusted.example.com/avatar.jpg");
        first.put("timeMs", ts);
        first.put("likeCount", 42);
        first.put("liked", true);
        first.put("ipLocation", "Shanghai");
        first.put("replyToAuthor", "Bob");
        first.put("replyToContent", "Agreed!");

        Map<String, Object> second = commentItem("c2", "Charlie", "Classic");
        second.put("timeText", "Yesterday 21:00");
        second.put("likeCount", -5);

        List<Object> items = new ArrayList<>();
        items.add(first);
        items.add(second);

        Map<String, Object> pageMap = new LinkedHashMap<>();
        pageMap.put("items", items);
        pageMap.put("nextCursor", "20");
        pageMap.put("totalCount", 128);
        pageMap.put("supportsLatest", false);

        SongCommentPage page = parseCommentPage(pageMap);

        assertEquals("20", page.nextCursor);
        assertEquals(128L, page.totalCount);
        assertFalse(page.supportsLatest);
        assertEquals(2, page.items.size());

        SongComment c1 = page.items.get(0);
        assertEquals("c1", c1.id);
        assertEquals("Alice", c1.author);
        assertEquals("", c1.avatarUrl);
        assertEquals("Great melody", c1.content);
        assertEquals(ts, c1.timeMs);
        String expectedTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .format(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()));
        assertEquals(expectedTime, c1.timeText);
        assertEquals(42L, c1.likeCount);
        assertTrue(c1.liked);
        assertEquals("Shanghai", c1.ipLocation);
        assertEquals("Bob", c1.replyToAuthor);
        assertEquals("Agreed!", c1.replyToContent);

        SongComment c2 = page.items.get(1);
        assertEquals("Yesterday 21:00", c2.timeText);
        assertEquals(0L, c2.likeCount);
    }

    @Test
    public void enforcesCommentPageAndFieldBounds() {
        Map<String, Object> valid = commentItem("c1", "Alice", "ok");

        Map<String, Object> tooMany = new LinkedHashMap<>();
        tooMany.put("items", Collections.nCopies(101, valid));
        assertThrows(PluginExecutionException.class, () -> parseCommentPage(tooMany));

        Map<String, Object> emptyContent = Collections.singletonMap(
                "items", Collections.singletonList(commentItem("c1", "Alice", "")));
        assertThrows(PluginExecutionException.class, () -> parseCommentPage(emptyContent));

        String hugeText = String.join("", Collections.nCopies(8193, "a"));
        Map<String, Object> tooLongContent = Collections.singletonMap(
                "items", Collections.singletonList(commentItem("c1", "Alice", hugeText)));
        assertThrows(PluginExecutionException.class, () -> parseCommentPage(tooLongContent));

        Map<String, Object> badEntry = Collections.singletonMap(
                "items", Collections.singletonList("not-an-object"));
        assertThrows(PluginExecutionException.class, () -> parseCommentPage(badEntry));
    }

    @Test
    public void parsesCommentImagesWithObjectNormalizationDedupCapAndDomainFilter() throws Exception {
        List<Object> rawImages = new ArrayList<>();
        rawImages.add("http://127.0.0.1/1.jpg");
        rawImages.add(Collections.singletonMap("originUrl", "http://127.0.0.1/2.jpg"));
        rawImages.add(Collections.singletonMap("url", "http://127.0.0.1/3.jpg"));
        rawImages.add(Collections.singletonMap("picUrl", "http://127.0.0.1/4.jpg"));
        rawImages.add(Collections.singletonMap("pcSquareUrl", "http://127.0.0.1/5.jpg"));
        rawImages.add("http://127.0.0.1/1.jpg");
        rawImages.add("https://evil.example.com/blocked.jpg");
        for (int i = 6; i <= 12; i++) {
            rawImages.add("http://127.0.0.1/" + i + ".jpg");
        }

        Map<String, Object> parent = commentItem("c1", "Alice", "Comment with pics");
        parent.put("images", rawImages);

        SongCommentPage page = parseCommentPage(
                Collections.singletonMap("items", Collections.singletonList(parent)),
                Collections.singletonList("127.0.0.1"));

        assertEquals(1, page.items.size());
        SongComment root = page.items.get(0);
        assertEquals(9, root.images.size());
        assertEquals("http://127.0.0.1/1.jpg", root.images.get(0));
        assertEquals("http://127.0.0.1/2.jpg", root.images.get(1));
        assertEquals("http://127.0.0.1/3.jpg", root.images.get(2));
        assertEquals("http://127.0.0.1/4.jpg", root.images.get(3));
        assertEquals("http://127.0.0.1/5.jpg", root.images.get(4));
        assertEquals("http://127.0.0.1/9.jpg", root.images.get(8));
        assertFalse(root.images.contains("https://evil.example.com/blocked.jpg"));
    }

    @Test
    public void parsesInlineRepliesAtDepthOneAndFiltersReplyAvatars() throws Exception {
        Map<String, Object> grandChild = commentItem("r2", "Dave", "Nested too deep");
        Map<String, Object> child = commentItem("r1", "Bob", "Inline reply");
        child.put("avatarUrl", "https://evil.example.com/bad-avatar.jpg");
        child.put("replies", Collections.singletonList(grandChild));

        Map<String, Object> childAllowed = commentItem("r3", "Carol", "Allowed avatar reply");
        childAllowed.put("avatarUrl", "http://127.0.0.1/carol.jpg");

        Map<String, Object> parent = commentItem("c1", "Alice", "Root comment");
        parent.put("replyCount", 5);
        parent.put("replies", List.of(child, childAllowed));

        SongCommentPage page = parseCommentPage(
                Collections.singletonMap("items", Collections.singletonList(parent)),
                Collections.singletonList("127.0.0.1"));

        SongComment root = page.items.get(0);
        assertEquals(5L, root.replyCount);
        assertEquals(2, root.replies.size());
        assertEquals("", root.replies.get(0).avatarUrl);
        assertTrue(root.replies.get(0).replies.isEmpty());
        assertEquals("http://127.0.0.1/carol.jpg", root.replies.get(1).avatarUrl);
    }
}
