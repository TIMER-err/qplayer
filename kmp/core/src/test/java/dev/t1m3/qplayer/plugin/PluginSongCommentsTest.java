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
        CorePluginHostApi hostApi = new CorePluginHostApi(
                temp.newFolder().toPath(),
                new PluginCredentialVault());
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
}
