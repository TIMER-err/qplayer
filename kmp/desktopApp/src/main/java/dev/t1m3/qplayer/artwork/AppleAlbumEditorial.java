package dev.t1m3.qplayer.artwork;

import com.google.gson.*;
import java.util.*;
import static dev.t1m3.qplayer.artwork.AppleArtistArtwork.*;

/** Apple album notes are accepted only for the matched album and credited artist. */
public final class AppleAlbumEditorial {
    private AppleAlbumEditorial() {}
    public static List<String> candidates(String json, String album, String artist) {
        return AppleMotionArtwork.candidateAlbumIds(json, album, artist, true);
    }
    public static String description(String json, String id, String album, String artist) {
        JsonArray rows = parse(json).getAsJsonArray("data");
        if (rows == null) return "";
        for (JsonElement row : rows) {
            if (!row.isJsonObject()) continue;
            JsonObject item = row.getAsJsonObject(), attrs = obj(item, "attributes");
            if (!id.equals(str(item, "id")) || AppleMotionArtwork.albumSimilarity(album, str(attrs, "name")) < .55 ||
                    AppleMotionArtwork.artistSimilarity(artist, str(attrs, "artistName")) < .45) continue;
            JsonObject notes = obj(attrs, "editorialNotes");
            String text = str(notes, "standard");
            if (text.trim().isEmpty()) text = str(notes, "short");
            return text.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("(?s)<[^>]*>", "")
                    .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
                    .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").trim();
        }
        return "";
    }
}
