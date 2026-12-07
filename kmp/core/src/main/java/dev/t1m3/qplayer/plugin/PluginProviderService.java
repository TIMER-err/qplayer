package dev.t1m3.qplayer.plugin;

import dev.t1m3.qplayer.media.Album;
import dev.t1m3.qplayer.media.HomeSection;
import dev.t1m3.qplayer.media.LyricsPayload;
import dev.t1m3.qplayer.media.MediaId;
import dev.t1m3.qplayer.media.MediaKind;
import dev.t1m3.qplayer.media.MediaRef;
import dev.t1m3.qplayer.media.Page;
import dev.t1m3.qplayer.media.Playlist;
import dev.t1m3.qplayer.media.ProviderHome;
import dev.t1m3.qplayer.media.Song;
import dev.t1m3.qplayer.media.SongComment;
import dev.t1m3.qplayer.media.SongCommentPage;
import dev.t1m3.qplayer.media.StreamDescriptor;
import dev.t1m3.qplayer.media.Artist;
import dev.t1m3.qplayer.util.Logger;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Validates JSON-like plugin responses and qualifies every native entity id. */
public final class PluginProviderService {
    private static final int MAX_LABEL_CHARS = 4096;
    private static final int MAX_DESCRIPTION_CHARS = 1024 * 1024;
    private static final int MAX_CURSOR_CHARS = 8192;
    private static final int MAX_STREAM_HEADERS = 64;
    private static final int MAX_COMMENT_TEXT_CHARS = 8192;
    private static final DateTimeFormatter COMMENT_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /** Upper bound on a playlist-cover image, before base64. Providers cap artwork
     *  well below this; the limit exists so a mis-picked file (a RAW photo, a video
     *  renamed to .jpg) fails with a clear message instead of inflating by 4/3 into
     *  a multi-megabyte string handed to the plugin actor. */
    public static final int MAX_COVER_IMAGE_BYTES = 8 * 1024 * 1024;
    private final PluginManager manager;
    private final CorePluginHostApi hostApi;

    public PluginProviderService(PluginManager manager, CorePluginHostApi hostApi) {
        this.manager = manager;
        this.hostApi = hostApi;
    }

    public CompletableFuture<Page<Song>> searchSongs(String provider, String query,
                                                      String cursor, int limit) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", query != null ? query : "");
        arguments.put("cursor", cursor != null ? cursor : "");
        arguments.put("limit", Math.max(1, Math.min(100, limit)));
        return manager.invoke(provider, ProviderCapability.SEARCH_SONGS.wireName(), arguments)
                .thenApply(raw -> parseSongPage(provider, raw));
    }

    public CompletableFuture<StreamDescriptor> resolveStream(MediaId id, String quality) {
        id.requireKind(MediaKind.SONG);
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("id", id.nativeId());
        arguments.put("quality", quality != null ? quality : "standard");
        return manager.invoke(id.provider(), ProviderCapability.RESOLVE_STREAM.wireName(), arguments)
                .thenApply(raw -> parseStream(id.provider(), raw));
    }

    public CompletableFuture<List<String>> hotSearch(String provider) {
        return manager.invoke(provider, ProviderCapability.HOT_SEARCH.wireName(),
                Collections.<String, Object>emptyMap()).thenApply(raw -> {
            List<Object> values = list(raw, "hot search response");
            List<String> result = new ArrayList<>();
            for (Object value : values) {
                String keyword = optionalString(value).trim();
                if (!keyword.isEmpty()) result.add(keyword);
                if (result.size() >= 50) break;
            }
            return Collections.unmodifiableList(result);
        });
    }

    public CompletableFuture<ProviderHome> home(String provider, int limit) {
        return manager.invoke(provider, ProviderCapability.HOME.wireName(),
                Collections.<String, Object>singletonMap("limit", Math.max(1, Math.min(100, limit))))
                .thenApply(raw -> parseHome(provider, raw));
    }

    public CompletableFuture<Page<Album>> searchAlbums(String provider, String query,
                                                        String cursor, int limit) {
        return searchEntities(provider, ProviderCapability.SEARCH_ALBUMS, query, cursor, limit)
                .thenApply(raw -> parseAlbumPage(provider, raw, "album search"));
    }

    public CompletableFuture<Page<Artist>> searchArtists(String provider, String query,
                                                          String cursor, int limit) {
        return searchEntities(provider, ProviderCapability.SEARCH_ARTISTS, query, cursor, limit)
                .thenApply(raw -> parseArtistPage(provider, raw));
    }

    public CompletableFuture<Page<Playlist>> searchPlaylists(String provider, String query,
                                                              String cursor, int limit) {
        return searchEntities(provider, ProviderCapability.SEARCH_PLAYLISTS, query, cursor, limit)
                .thenApply(raw -> parsePlaylistPage(provider, raw));
    }

    public CompletableFuture<Playlist> playlist(MediaId id) {
        id.requireKind(MediaKind.PLAYLIST);
        // A big playlist is the slowest thing a provider is asked for, and "it is
        // slow" can mean the service, the plugin's own JS, or this validation pass.
        // One line per open says which, without needing a profiler attached.
        final long startedAtNanos = System.nanoTime();
        return manager.invoke(id.provider(), ProviderCapability.PLAYLIST_DETAILS.wireName(),
                Collections.<String, Object>singletonMap("id", id.nativeId()))
                .thenApply(raw -> {
                    long providerMs = (System.nanoTime() - startedAtNanos) / 1_000_000L;
                    long parseStartNanos = System.nanoTime();
                    Playlist playlist = parsePlaylist(id.provider(), map(raw, "playlist"));
                    Logger.info("playlist {}: {} tracks, provider {} ms, validate {} ms",
                            id, playlist.songs.size(), providerMs,
                            (System.nanoTime() - parseStartNanos) / 1_000_000L);
                    return playlist;
                });
    }

    public CompletableFuture<List<Song>> songsByIds(String provider, List<String> canonicalIds) {
        List<String> nativeIds = new ArrayList<>();
        if (canonicalIds != null) {
            for (String value : canonicalIds) {
                MediaId id = MediaId.parse(value).requireKind(MediaKind.SONG);
                if (!provider.equals(id.provider())) {
                    throw new IllegalArgumentException("song provider mismatch");
                }
                nativeIds.add(id.nativeId());
                if (nativeIds.size() >= 500) break;
            }
        }
        return manager.invoke(provider, ProviderCapability.SONG_DETAILS.wireName(),
                Collections.<String, Object>singletonMap("ids", nativeIds)).thenApply(raw -> {
            List<Object> values = boundedList(raw, "songDetails response", 500);
            return Collections.unmodifiableList(parseSongs(provider, values, "songDetails"));
        });
    }

    /** Validate song DTOs already produced inside the same plugin invocation.
     * This avoids recursively invoking a plugin actor when a background handler
     * asks the host to replace the queue. */
    public List<Song> validateSongs(String provider, Object raw) {
        if (!(raw instanceof List)) throw new PluginExecutionException("songs must be an array");
        List<?> values = (List<?>) raw;
        if (values.size() > 500) {
            throw new PluginExecutionException("too many songs");
        }
        List<Song> songs = new ArrayList<>();
        for (Object value : values) songs.add(parseSong(provider, map(value, "song")));
        return songs;
    }

    public CompletableFuture<Artist> artist(MediaId id) {
        id.requireKind(MediaKind.ARTIST);
        return manager.invoke(id.provider(), ProviderCapability.ARTIST_DETAILS.wireName(),
                Collections.<String, Object>singletonMap("id", id.nativeId()))
                .thenApply(raw -> parseArtist(id.provider(), map(raw, "artist")));
    }

    public CompletableFuture<Page<Song>> artistSongs(MediaId artistId, String cursor, int limit) {
        artistId.requireKind(MediaKind.ARTIST);
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("id", artistId.nativeId());
        arguments.put("cursor", cursor == null ? "" : cursor);
        arguments.put("limit", Math.max(1, Math.min(200, limit)));
        return manager.invoke(artistId.provider(), ProviderCapability.ARTIST_SONGS.wireName(), arguments)
                .thenApply(raw -> parseSongPage(artistId.provider(), raw));
    }

    /** Fetch a cursor page of comments for a song from its owning plugin. */
    public CompletableFuture<SongCommentPage> songComments(MediaId id, String sort,
                                                           String cursor, int limit) {
        id.requireKind(MediaKind.SONG);
        String normalizedSort = "latest".equals(sort) ? "latest" : "hot";
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("id", id.nativeId());
        arguments.put("sort", normalizedSort);
        arguments.put("cursor", cursor != null ? cursor : "");
        arguments.put("limit", Math.max(1, Math.min(100, limit)));
        return manager.invoke(id.provider(), ProviderCapability.SONG_COMMENTS.wireName(), arguments)
                .thenApply(raw -> parseCommentPage(id.provider(), raw, true));
    }

    /** Fetch a cursor page of replies for a specific song comment from its owning plugin. */
    public CompletableFuture<SongCommentPage> songCommentReplies(MediaId id, String commentId,
                                                                 String cursor, int limit) {
        id.requireKind(MediaKind.SONG);
        String targetCommentId = commentId != null ? commentId.trim() : "";
        if (targetCommentId.isEmpty()) {
            throw new IllegalArgumentException("commentId is required");
        }
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("id", id.nativeId());
        arguments.put("commentId", targetCommentId);
        arguments.put("cursor", cursor != null ? cursor : "");
        arguments.put("limit", Math.max(1, Math.min(100, limit)));
        return manager.invoke(id.provider(), ProviderCapability.SONG_COMMENT_REPLIES.wireName(), arguments)
                .thenApply(raw -> parseCommentPage(id.provider(), raw, false));
    }

    public CompletableFuture<Album> album(MediaId id) {
        id.requireKind(MediaKind.ALBUM);
        return manager.invoke(id.provider(), ProviderCapability.ALBUM_DETAILS.wireName(),
                Collections.<String, Object>singletonMap("id", id.nativeId()))
                .thenApply(raw -> parseAlbum(id.provider(), map(raw, "album")));
    }

    public CompletableFuture<Page<Album>> savedAlbums(String provider, String cursor, int limit) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("cursor", cursor);
        arguments.put("limit", Math.max(1, Math.min(100, limit)));
        return manager.invoke(provider, ProviderCapability.SAVED_ALBUMS.wireName(), arguments)
                .thenApply(raw -> parseAlbumPage(provider, raw, "saved albums"));
    }

    public CompletableFuture<Boolean> isAlbumSubscribed(MediaId id) {
        return albumSubscription(id, "status");
    }

    public CompletableFuture<Boolean> setAlbumSubscribed(MediaId id, boolean subscribed) {
        if (!subscribed) return albumSubscription(id, "unsubscribe");
        id.requireKind(MediaKind.ALBUM);
        return manager.invoke(id.provider(), ProviderCapability.ALBUM_SUBSCRIBE.wireName(),
                Collections.singletonMap("id", id.nativeId())).thenApply(PluginProviderService::albumSubscriptionResult);
    }

    private CompletableFuture<Boolean> albumSubscription(MediaId id, String operation) {
        id.requireKind(MediaKind.ALBUM);
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("id", id.nativeId());
        arguments.put("operation", operation);
        return manager.invoke(id.provider(), ProviderCapability.ALBUM_SUBSCRIPTION.wireName(),
                arguments).thenApply(PluginProviderService::albumSubscriptionResult);
    }

    private static boolean albumSubscriptionResult(Object raw) {
        if (raw instanceof Boolean value) return value;
        throw new IllegalArgumentException("album subscription must return a boolean");
    }

    public CompletableFuture<List<Song>> recent(String provider, int limit) {
        return songList(provider, ProviderCapability.RECENT,
                Collections.<String, Object>singletonMap("limit", Math.max(1, Math.min(500, limit))));
    }

    public CompletableFuture<List<Playlist>> userPlaylists(String provider, int limit) {
        return manager.invoke(provider, ProviderCapability.USER_PLAYLISTS.wireName(),
                Collections.<String, Object>singletonMap("limit",
                        Math.max(1, Math.min(500, limit)))).thenApply(raw -> {
            List<Object> values = boundedList(raw, "userPlaylists response", 500);
            List<Playlist> result = new ArrayList<>();
            for (Object value : values) result.add(parsePlaylist(provider, map(value, "playlist")));
            return Collections.unmodifiableList(result);
        });
    }

    public CompletableFuture<List<Song>> recommendations(String provider, int limit) {
        return songList(provider, ProviderCapability.HOME,
                Collections.<String, Object>singletonMap("operation", "recommendSongs"));
    }

    /** Query the provider's liked-song set. The provider returns native song ids;
     * the host qualifies them before exposing or comparing them. */
    public CompletableFuture<Set<String>> likedSongs(String provider) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("operation", "list");
        return manager.invoke(provider, ProviderCapability.LIKE.wireName(), arguments)
                .thenApply(raw -> {
                    Set<String> result = new LinkedHashSet<>();
                    for (Object value : boundedList(raw, "like list response", 100_000)) {
                        String nativeId = optionalString(value);
                        if (!nativeId.isEmpty()) {
                            result.add(MediaId.of(provider, MediaKind.SONG, nativeId).toString());
                        }
                        if (result.size() >= 100_000) {
                            throw new PluginExecutionException("plugin returned too many liked songs");
                        }
                    }
                    return Collections.unmodifiableSet(result);
                });
    }

    public CompletableFuture<Boolean> setLiked(MediaId songId, boolean liked) {
        songId.requireKind(MediaKind.SONG);
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("operation", "set");
        arguments.put("id", songId.nativeId());
        arguments.put("liked", liked);
        return manager.invoke(songId.provider(), ProviderCapability.LIKE.wireName(), arguments)
                .thenApply(PluginProviderService::successValue);
    }

    public CompletableFuture<Boolean> mutatePlaylist(MediaId playlistId, String operation,
                                                       List<MediaId> songs, String name) {
        playlistId.requireKind(MediaKind.PLAYLIST);
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("operation", requiredOperation(operation));
        arguments.put("playlistId", playlistId.nativeId());
        if (name != null) arguments.put("name", name);
        List<String> nativeIds = new ArrayList<>();
        if (songs != null) {
            for (MediaId song : songs) {
                song.requireKind(MediaKind.SONG);
                if (!playlistId.provider().equals(song.provider())) {
                    throw new IllegalArgumentException("playlist and song provider mismatch");
                }
                nativeIds.add(song.nativeId());
                if (nativeIds.size() > 1000) {
                    throw new IllegalArgumentException("too many playlist mutation songs");
                }
            }
        }
        arguments.put("songIds", nativeIds);
        return manager.invoke(playlistId.provider(),
                        ProviderCapability.PLAYLIST_MUTATION.wireName(), arguments)
                .thenApply(PluginProviderService::successValue);
    }

    /**
     * Save a new song order for a playlist the user owns.
     *
     * <p>Takes the whole arrangement rather than the one row that moved: NetEase's
     * and QQ's endpoints both rewrite the playlist's track list wholesale, so a
     * from/to pair would only have to be expanded back into this on the other side
     * of the boundary — and a plugin that reconstructed it from a stale copy of the
     * playlist would silently reorder the wrong songs.
     */
    public CompletableFuture<Boolean> reorderPlaylist(MediaId playlistId, List<MediaId> ordered) {
        playlistId.requireKind(MediaKind.PLAYLIST);
        if (ordered == null || ordered.isEmpty()) {
            throw new IllegalArgumentException("playlist order is empty");
        }
        List<String> nativeIds = new ArrayList<>(ordered.size());
        Set<String> seen = new LinkedHashSet<>();
        for (MediaId song : ordered) {
            song.requireKind(MediaKind.SONG);
            if (!playlistId.provider().equals(song.provider())) {
                throw new IllegalArgumentException("playlist and song provider mismatch");
            }
            // A duplicated id would make the provider's own de-duplication decide
            // which copy survives, quietly dropping a row the user can still see.
            if (!seen.add(song.nativeId())) {
                throw new IllegalArgumentException("playlist order repeats a song");
            }
            nativeIds.add(song.nativeId());
            if (nativeIds.size() > 10_000) {
                throw new IllegalArgumentException("too many songs to reorder");
            }
        }
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("playlistId", playlistId.nativeId());
        arguments.put("songIds", nativeIds);
        return manager.invoke(playlistId.provider(),
                        ProviderCapability.PLAYLIST_REORDER.wireName(), arguments)
                .thenApply(PluginProviderService::successValue);
    }

    /**
     * Replace a playlist's artwork with a picked image.
     *
     * <p>The bytes are base64'd rather than passed through as a byte array because
     * the plugin boundary is JSON-shaped; a JS handler receives {@code imageBase64}
     * as a plain string. Whatever provider-specific upload dance produces an image
     * id — and any cropping or aspect requirement — belongs to the plugin: the host
     * deliberately forwards the file the user chose, unmodified.
     *
     * @param filename the picked file's display name, which some providers use to
     *                 infer a format; never a path.
     * @param mimeType best-effort content type, or "" when the host could not tell.
     */
    public CompletableFuture<Boolean> setPlaylistCover(MediaId playlistId, byte[] image,
                                                        String filename, String mimeType) {
        playlistId.requireKind(MediaKind.PLAYLIST);
        if (image == null || image.length == 0) {
            throw new IllegalArgumentException("playlist cover image is empty");
        }
        if (image.length > MAX_COVER_IMAGE_BYTES) {
            throw new IllegalArgumentException("playlist cover image is too large");
        }
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("playlistId", playlistId.nativeId());
        arguments.put("imageBase64", java.util.Base64.getEncoder().encodeToString(image));
        arguments.put("filename", boundedString(filename, MAX_LABEL_CHARS, "cover.filename", false));
        arguments.put("mimeType", boundedString(mimeType, MAX_LABEL_CHARS, "cover.mimeType", false));
        return manager.invoke(playlistId.provider(),
                        ProviderCapability.PLAYLIST_COVER.wireName(), arguments)
                .thenApply(PluginProviderService::successValue);
    }

    /** Create is the only playlist mutation without an existing playlist id.
     * Returns the canonical id of the new playlist, or an empty string when a
     * provider reports success without returning one. */
    public CompletableFuture<String> createPlaylist(String provider, String name, boolean privateList) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("operation", "create");
        arguments.put("name", name != null ? name : "");
        arguments.put("private", privateList);
        return manager.invoke(provider, ProviderCapability.PLAYLIST_MUTATION.wireName(), arguments)
                .thenApply(raw -> {
                    if (raw instanceof Map) {
                        String id = optionalString(map(raw, "create playlist response").get("id"));
                        return id.isEmpty() ? "" : qualify(provider, MediaKind.PLAYLIST, id);
                    }
                    String id = optionalString(raw);
                    return id.isEmpty() ? "" : qualify(provider, MediaKind.PLAYLIST, id);
                });
    }

    public CompletableFuture<Void> scrobble(MediaId songId, long playedMs,
                                             long durationMs, boolean completed, String phase) {
        songId.requireKind(MediaKind.SONG);
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("id", songId.nativeId());
        arguments.put("playedMs", Math.max(0L, playedMs));
        arguments.put("durationMs", Math.max(0L, durationMs));
        arguments.put("completed", completed);
        arguments.put("phase", phase);
        return manager.invoke(songId.provider(), ProviderCapability.SCROBBLE.wireName(), arguments)
                .thenApply(ignored -> null);
    }

    public CompletableFuture<List<Song>> heartRecommendations(MediaId seedSong,
                                                                MediaId playlistId,
                                                                int limit) {
        seedSong.requireKind(MediaKind.SONG);
        playlistId.requireKind(MediaKind.PLAYLIST);
        if (!seedSong.provider().equals(playlistId.provider())) {
            throw new IllegalArgumentException("heart recommendation provider mismatch");
        }
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("songId", seedSong.nativeId());
        arguments.put("playlistId", playlistId.nativeId());
        arguments.put("limit", Math.max(1, Math.min(500, limit)));
        return songList(seedSong.provider(), ProviderCapability.HEART_RECOMMENDATION, arguments);
    }

    public CompletableFuture<String> share(MediaId id) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("id", id.nativeId());
        arguments.put("kind", id.kind().wireName());
        return manager.invoke(id.provider(), ProviderCapability.SHARE.wireName(), arguments)
                .thenApply(raw -> requiredString(raw, "share URL"));
    }

    public CompletableFuture<LyricsPayload> lyrics(MediaId id) {
        id.requireKind(MediaKind.SONG);
        return manager.invoke(id.provider(), ProviderCapability.LYRICS.wireName(),
                Collections.<String, Object>singletonMap("id", id.nativeId()))
                .thenApply(this::parseLyrics);
    }

    /**
     * Ask a provider advertising {@link ProviderCapability#MATCH_SONG} to locate a
     * playable equivalent of a track by metadata. Returns null when no match is found.
     */
    public CompletableFuture<Song> matchSong(String provider, String title, String artist,
                                             String album, long durationMs) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("title", title != null ? title : "");
        arguments.put("artist", artist != null ? artist : "");
        arguments.put("album", album != null ? album : "");
        arguments.put("durationMs", Math.max(0L, durationMs));
        return manager.invoke(provider, ProviderCapability.MATCH_SONG.wireName(), arguments)
                .thenApply(raw -> parseMatchedSong(provider, raw));
    }

    private Song parseMatchedSong(String provider, Object raw) {
        if (raw == null) return null;
        if (raw instanceof List) {
            List<Song> parsed = parseSongs(provider,
                    boundedList(raw, "matchSong response", 20), "matchSong");
            return pickBestMatchedSong(parsed);
        }
        Map<String, Object> object = map(raw, "matchSong response");
        Object nestedSong = object.get("song");
        if (nestedSong instanceof Map) {
            return parseSong(provider, map(nestedSong, "matchSong.song"));
        }
        Object items = object.get("items");
        if (items instanceof List) {
            List<Song> parsed = parseSongs(provider,
                    boundedList(items, "matchSong.items", 20), "matchSong");
            return pickBestMatchedSong(parsed);
        }
        if (optionalString(object.get("id")).isEmpty()) return null;
        return parseSong(provider, object);
    }

    private static Song pickBestMatchedSong(List<Song> candidates) {
        if (candidates.isEmpty()) return null;
        for (Song candidate : candidates) {
            if (candidate.playable && !candidate.restricted) return candidate;
        }
        return candidates.get(0);
    }

    private Page<Song> parseSongPage(String provider, Object raw) {
        Map<String, Object> object = map(raw, "searchSongs response");
        List<Object> items = boundedList(object.get("items"), "searchSongs.items", 200);
        Page<Song> page = new Page<>();
        page.items.addAll(parseSongs(provider, items, "searchSongs"));
        page.nextCursor = boundedString(object.get("nextCursor"), MAX_CURSOR_CHARS,
                "searchSongs.nextCursor", false);
        return page;
    }

    private CompletableFuture<Object> searchEntities(String provider, ProviderCapability capability,
                                                      String query, String cursor, int limit) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", query != null ? query : "");
        arguments.put("cursor", cursor != null ? cursor : "");
        arguments.put("limit", Math.max(1, Math.min(100, limit)));
        return manager.invoke(provider, capability.wireName(), arguments);
    }

    private CompletableFuture<List<Song>> songList(String provider, ProviderCapability capability,
                                                    Map<String, Object> arguments) {
        return manager.invoke(provider, capability.wireName(), arguments).thenApply(raw -> {
            List<Object> values = boundedList(raw, capability.wireName() + " response", 500);
            return Collections.unmodifiableList(
                    parseSongs(provider, values, capability.wireName()));
        });
    }

    private ProviderHome parseHome(String provider, Object raw) {
        Map<String, Object> value = map(raw, "home response");
        ProviderHome home = new ProviderHome();
        Object songs = value.get("songs");
        if (songs instanceof List) {
            home.songs.addAll(parseSongs(provider,
                    boundedList(songs, "home songs", 100), "home songs"));
        }
        Object playlists = value.get("playlists");
        if (playlists instanceof List) {
            for (Object item : boundedList(playlists, "home playlists", 100)) {
                home.playlists.add(parsePlaylist(provider, map(item, "playlist")));
            }
        }
        Object sections = value.get("sections");
        if (sections instanceof List) {
            for (Object item : boundedList(sections, "home sections", 6)) {
                Map<String, Object> object = map(item, "home section");
                HomeSection section = new HomeSection();
                section.title = boundedString(object.get("title"), MAX_LABEL_CHARS,
                        "home section title", false);
                for (Object entry : boundedList(object.get("playlists"),
                        "home section playlists", 30)) {
                    section.playlists.add(parsePlaylist(provider, map(entry, "playlist")));
                }
                // A titled group with nothing in it is only chrome.
                if (!section.playlists.isEmpty()) home.sections.add(section);
            }
        }
        return home;
    }

    private Page<Album> parseAlbumPage(String provider, Object raw, String label) {
        Map<String, Object> value = map(raw, label + " response");
        Page<Album> page = new Page<>();
        for (Object item : boundedList(value.get("items"), label + " items", 200)) {
            page.items.add(parseAlbum(provider, map(item, "album")));
        }
        page.nextCursor = boundedString(value.get("nextCursor"), MAX_CURSOR_CHARS,
                label + " nextCursor", false);
        return page;
    }

    private Page<Artist> parseArtistPage(String provider, Object raw) {
        Map<String, Object> value = map(raw, "artist search response");
        Page<Artist> page = new Page<>();
        for (Object item : boundedList(value.get("items"), "artist search items", 200)) {
            page.items.add(parseArtist(provider, map(item, "artist")));
        }
        page.nextCursor = boundedString(value.get("nextCursor"), MAX_CURSOR_CHARS,
                "artist search nextCursor", false);
        return page;
    }

    private Page<Playlist> parsePlaylistPage(String provider, Object raw) {
        Map<String, Object> value = map(raw, "playlist search response");
        Page<Playlist> page = new Page<>();
        for (Object item : boundedList(value.get("items"), "playlist search items", 200)) {
            page.items.add(parsePlaylist(provider, map(item, "playlist")));
        }
        page.nextCursor = boundedString(value.get("nextCursor"), MAX_CURSOR_CHARS,
                "playlist search nextCursor", false);
        return page;
    }

    /**
     * A source's small artwork variant, when it has one. List rows draw at ~48dp
     * but the full-size cover is routinely a megapixel JPEG, and every visible row
     * fetches and decodes one while scrolling. Falls back to the full URL, and is
     * held to the same network grant.
     */
    private String artworkThumb(String provider, Map<String, Object> object, String full) {
        String thumb = allowedUrl(provider, optionalString(object.get("artworkThumbUrl")));
        return thumb.isEmpty() ? full : thumb;
    }

    /**
     * Parse a batch of song DTOs, dropping entries the provider could not describe
     * instead of failing the whole batch.
     *
     * <p>One malformed song used to sink everything around it. Services hand back
     * stub entries for delisted or region-locked tracks — no id, and sometimes no
     * title either — and a single one of those anywhere in a playlist, album, home
     * shelf or search page made the entire response throw, so the user got an empty
     * page instead of the other 49 songs. A provider can pre-filter (QQ's songsOf
     * drops entries with no mid for exactly this reason) but the host should not
     * depend on every provider having remembered to, for every field.
     *
     * <p>Deliberately not used by {@link #validateSongs}: there the plugin is asking
     * the host to replace the queue with a list it built itself, so a bad entry is
     * the plugin's own bug and should surface rather than be silently dropped.
     */
    private List<Song> parseSongs(String provider, List<Object> values, String label) {
        List<Song> songs = new ArrayList<>(values.size());
        int dropped = 0;
        for (Object value : values) {
            try {
                songs.add(parseSong(provider, map(value, "song")));
            } catch (PluginExecutionException | IllegalArgumentException malformed) {
                if (dropped == 0) {
                    Logger.warn("plugin {} {}: dropping unusable song entry: {}",
                            provider, label, malformed.getMessage());
                }
                dropped++;
            }
        }
        if (dropped > 1) {
            Logger.warn("plugin {} {}: dropped {} unusable song entries in total",
                    provider, label, dropped);
        }
        return songs;
    }

    private Song parseSong(String provider, Map<String, Object> object) {
        Song song = new Song();
        song.id = qualify(provider, MediaKind.SONG, object.get("id"));
        song.title = boundedString(object.get("title"), MAX_LABEL_CHARS, "song.title", true);
        song.name = song.title;
        song.durationMs = boundedLong(object.get("durationMs"), 0L,
                31L * 24L * 60L * 60L * 1000L, "song.durationMs");
        song.artworkUrl = allowedUrl(provider, optionalString(object.get("artworkUrl")));
        song.coverUrl = song.artworkUrl;
        song.coverThumbPath = artworkThumb(provider, object, song.artworkUrl);
        song.isrc = optionalString(object.get("isrc"));
        song.playable = !Boolean.FALSE.equals(object.get("playable"));
        song.trial = Boolean.TRUE.equals(object.get("trial"));
        song.restricted = Boolean.TRUE.equals(object.get("restricted"));
        Object artists = object.get("artists");
        if (artists instanceof List) {
            for (Object rawArtist : boundedList(artists, "song artists", 64)) {
                Map<String, Object> artist = map(rawArtist, "song.artist");
                // A credit carrying no display name is nothing the UI can show, and
                // real catalogs do contain them (cloud-disk uploads, delisted or
                // merged artists). Dropping that one credit keeps the rest of an
                // otherwise valid playlist/album openable, which rejecting the whole
                // response would not.
                String name = boundedString(artist.get("name"), MAX_LABEL_CHARS,
                        "artist.name", false);
                if (name.isEmpty()) continue;
                song.artists.add(new MediaRef(
                        qualify(provider, MediaKind.ARTIST, artist.get("id")), name));
            }
        }
        populateSongArtistAliases(song);
        Object rawAlbum = object.get("album");
        if (rawAlbum instanceof Map) {
            Map<String, Object> album = map(rawAlbum, "song.album");
            // Same rule as the credits above: an unnamed album reference is left
            // unset (the field is optional anyway) instead of failing the song.
            String albumName = boundedString(album.get("name"), MAX_LABEL_CHARS,
                    "album.name", false);
            if (!albumName.isEmpty()) {
                song.album = new MediaRef(
                        qualify(provider, MediaKind.ALBUM, album.get("id")), albumName);
            }
        }
        return song;
    }

    private Playlist parsePlaylist(String provider, Map<String, Object> object) {
        Playlist playlist = new Playlist();
        playlist.id = qualify(provider, MediaKind.PLAYLIST, object.get("id"));
        playlist.name = boundedString(object.get("name"), MAX_LABEL_CHARS,
                "playlist.name", true);
        playlist.description = boundedString(object.get("description"),
                MAX_DESCRIPTION_CHARS, "playlist.description", false);
        playlist.artworkUrl = allowedUrl(provider, optionalString(object.get("artworkUrl")));
        playlist.coverUrl = playlist.artworkUrl;
        playlist.coverThumbPath = artworkThumb(provider, object, playlist.artworkUrl);
        playlist.trackCount = boundedLong(object.get("trackCount"), 0L,
                Long.MAX_VALUE, "playlist.trackCount");
        playlist.playCount = boundedLong(object.get("playCount"), 0L,
                Long.MAX_VALUE, "playlist.playCount");
        playlist.subscribed = Boolean.TRUE.equals(object.get("subscribed"));
        playlist.owned = Boolean.TRUE.equals(object.get("owned"));
        playlist.mutable = playlist.owned;
        playlist.deletable = playlist.owned;
        if (object.containsKey("mutable")) playlist.mutable = Boolean.TRUE.equals(object.get("mutable"));
        if (object.containsKey("deletable")) playlist.deletable = Boolean.TRUE.equals(object.get("deletable"));
        if (object.get("owner") instanceof Map) {
            Map<String, Object> owner = map(object.get("owner"), "playlist.owner");
            String ownerId = optionalString(owner.get("id"));
            playlist.owner = new MediaRef(ownerId.isEmpty() ? ""
                    : qualify(provider, MediaKind.USER, ownerId),
                    boundedString(owner.get("name"), MAX_LABEL_CHARS,
                            "playlist.owner.name", false));
        }
        if (object.get("songs") instanceof List) {
            playlist.songs.addAll(parseSongs(provider,
                    boundedList(object.get("songs"), "playlist songs", 20_000),
                    "playlist songs"));
        }
        return playlist;
    }

    private Album parseAlbum(String provider, Map<String, Object> object) {
        Album album = new Album();
        album.id = qualify(provider, MediaKind.ALBUM, object.get("id"));
        album.name = boundedString(object.get("name"), MAX_LABEL_CHARS,
                "album.name", true);
        album.artworkUrl = allowedUrl(provider, optionalString(object.get("artworkUrl")));
        album.coverUrl = album.artworkUrl;
        album.coverThumbPath = artworkThumb(provider, object, album.artworkUrl);
        album.publishTimeMs = longValue(object.get("publishTimeMs"), 0L);
        album.description = boundedString(object.get("description"),
                MAX_DESCRIPTION_CHARS, "album.description", false);
        album.trackCount = (int) boundedLong(object.get("trackCount"), 0L,
                1_000_000L, "album.trackCount");
        if (object.get("artists") instanceof List) {
            for (Object item : boundedList(object.get("artists"), "album artists", 64)) {
                Map<String, Object> artist = map(item, "album.artist");
                String name = boundedString(artist.get("name"), MAX_LABEL_CHARS,
                        "artist.name", false);
                if (name.isEmpty()) continue;
                album.artists.add(new MediaRef(
                        qualify(provider, MediaKind.ARTIST, artist.get("id")), name));
            }
        }
        if (!album.artists.isEmpty()) {
            album.artistName = album.artists.get(0).name;
            album.artistMediaId = album.artists.get(0).id;
        }
        if (object.get("songs") instanceof List) {
            album.songs.addAll(parseSongs(provider,
                    boundedList(object.get("songs"), "album songs", 5000), "album songs"));
        }
        return album;
    }

    private Artist parseArtist(String provider, Map<String, Object> object) {
        Artist artist = new Artist();
        artist.id = qualify(provider, MediaKind.ARTIST, object.get("id"));
        artist.name = boundedString(object.get("name"), MAX_LABEL_CHARS,
                "artist.name", true);
        artist.artworkUrl = allowedUrl(provider, optionalString(object.get("artworkUrl")));
        artist.coverUrl = artist.artworkUrl;
        artist.coverThumbPath = artworkThumb(provider, object, artist.artworkUrl);
        artist.description = boundedString(object.get("description"),
                MAX_DESCRIPTION_CHARS, "artist.description", false);
        artist.albumCount = (int) boundedLong(object.get("albumCount"), 0L,
                1_000_000L, "artist.albumCount");
        artist.songCount = (int) boundedLong(object.get("songCount"), 0L,
                10_000_000L, "artist.songCount");
        if (object.get("songs") instanceof List) {
            artist.songs.addAll(parseSongs(provider,
                    boundedList(object.get("songs"), "artist songs", 1000), "artist songs"));
        }
        if (object.get("albums") instanceof List) {
            for (Object item : boundedList(object.get("albums"), "artist albums", 1000)) {
                artist.albums.add(parseAlbum(provider, map(item, "album")));
            }
        }
        return artist;
    }

    private static void populateSongArtistAliases(Song song) {
        StringBuilder names = new StringBuilder();
        StringBuilder ids = new StringBuilder();
        for (MediaRef artist : song.artists) {
            if (names.length() > 0) names.append(" / ");
            names.append(artist.name);
            if (ids.length() > 0) ids.append(',');
            ids.append(artist.id);
        }
        song.artist = names.toString();
        song.artistIdsCsv = ids.toString();
        song.artistNamesCsv = joinArtistNames(song.artists);
        if (!song.artists.isEmpty()) song.artistMediaId = song.artists.get(0).id;
    }

    private static String joinArtistNames(List<MediaRef> artists) {
        StringBuilder value = new StringBuilder();
        for (MediaRef artist : artists) {
            if (value.length() > 0) value.append((char) 1);
            value.append(artist.name);
        }
        return value.toString();
    }

    private StreamDescriptor parseStream(String provider, Object raw) {
        Map<String, Object> object = map(raw, "resolveStream response");
        StreamDescriptor descriptor = new StreamDescriptor();
        descriptor.url = requiredString(object.get("url"), "stream.url");
        if (!hostApi.allowsReturnedUrl(provider, descriptor.url)) {
            throw new PluginExecutionException("plugin returned a stream URL outside its grant");
        }
        Object headers = object.get("headers");
        if (headers instanceof Map) {
            if (((Map<?, ?>) headers).size() > MAX_STREAM_HEADERS) {
                throw new PluginExecutionException("stream returned too many headers");
            }
            for (Map.Entry<?, ?> header : ((Map<?, ?>) headers).entrySet()) {
                String name = String.valueOf(header.getKey());
                String value = String.valueOf(header.getValue());
                if (!name.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,128}")
                        || value.length() > 8192 || value.indexOf('\r') >= 0
                        || value.indexOf('\n') >= 0) {
                    throw new PluginExecutionException("stream returned an invalid header");
                }
                if ("Host".equalsIgnoreCase(name) || "Content-Length".equalsIgnoreCase(name)
                        || "Connection".equalsIgnoreCase(name)) continue;
                descriptor.headers.put(name, value);
            }
        }
        descriptor.mimeType = optionalString(object.get("mimeType"));
        descriptor.expiresAtMs = longValue(object.get("expiresAtMs"), 0L);
        descriptor.trial = Boolean.TRUE.equals(object.get("trial"));
        descriptor.cacheable = !Boolean.FALSE.equals(object.get("cacheable"));
        Object rendition = object.get("renditionId");
        if (rendition != null) descriptor.renditionId = qualify(provider, MediaKind.SONG, rendition);
        return descriptor;
    }

    private LyricsPayload parseLyrics(Object raw) {
        Map<String, Object> object = map(raw, "lyrics response");
        List<Object> assets = list(object.get("assets"), "lyrics.assets");
        if (assets.size() > 12) throw new PluginExecutionException("plugin returned too many lyric assets");
        LyricsPayload payload = new LyricsPayload();
        for (Object rawAsset : assets) {
            Map<String, Object> value = map(rawAsset, "lyric asset");
            LyricsPayload.Asset asset = new LyricsPayload.Asset();
            asset.format = requiredString(value.get("format"), "lyric format").toLowerCase();
            if (!("lrc".equals(asset.format) || "yrc".equals(asset.format)
                    || "ttml".equals(asset.format))) {
                throw new PluginExecutionException("unsupported lyric format " + asset.format);
            }
            asset.role = optionalString(value.get("role"));
            if (asset.role.isEmpty()) asset.role = "original";
            if (!("original".equals(asset.role) || "translation".equals(asset.role)
                    || "romanization".equals(asset.role))) {
                throw new PluginExecutionException("unsupported lyric role " + asset.role);
            }
            asset.text = requiredString(value.get("text"), "lyric text");
            if (asset.text.length() > 4 * 1024 * 1024) {
                throw new PluginExecutionException("lyric text is too large");
            }
            payload.assets.add(asset);
        }
        return payload;
    }

    private SongCommentPage parseCommentPage(String provider, Object raw) {
        return parseCommentPage(provider, raw, true);
    }

    private SongCommentPage parseCommentPage(String provider, Object raw, boolean allowNestedReplies) {
        Map<String, Object> root = map(raw, "comment page");
        SongCommentPage page = new SongCommentPage();
        List<Object> rawItems = boundedList(root.get("items"), "comment items", 100);
        for (Object entry : rawItems) {
            page.items.add(parseCommentItem(provider, map(entry, "comment item"), allowNestedReplies));
        }
        page.nextCursor = boundedString(root.get("nextCursor"), MAX_CURSOR_CHARS,
                "comment.nextCursor", false);
        page.totalCount = longValue(root.get("totalCount"), -1L);
        Object supportsLatest = root.get("supportsLatest");
        page.supportsLatest = supportsLatest == null || Boolean.TRUE.equals(supportsLatest);
        return page;
    }

    private SongComment parseCommentItem(String provider, Map<String, Object> item, boolean allowNestedReplies) {
        SongComment comment = new SongComment();
        comment.id = boundedString(item.get("id"), 256, "comment.id", false);
        comment.author = boundedString(item.get("author"), 256, "comment.author", false);
        comment.avatarUrl = allowedUrl(provider,
                boundedString(item.get("avatarUrl"), 4096, "comment.avatarUrl", false));
        comment.content = boundedString(item.get("content"), MAX_COMMENT_TEXT_CHARS,
                "comment.content", true);
        comment.timeMs = longValue(item.get("timeMs"), 0L);
        comment.timeText = boundedString(item.get("timeText"), 128, "comment.timeText", false);
        if (comment.timeText.isEmpty() && comment.timeMs > 0L) {
            comment.timeText = COMMENT_TIME_FMT.format(
                    Instant.ofEpochMilli(comment.timeMs).atZone(ZoneId.systemDefault()));
        }
        comment.likeCount = Math.max(0L, longValue(item.get("likeCount"), 0L));
        comment.liked = Boolean.TRUE.equals(item.get("liked"));
        comment.ipLocation = boundedString(item.get("ipLocation"), 128, "comment.ipLocation", false);
        comment.replyToAuthor = boundedString(item.get("replyToAuthor"), 256,
                "comment.replyToAuthor", false);
        comment.replyToContent = boundedString(item.get("replyToContent"), 4096,
                "comment.replyToContent", false);
        comment.replyCount = Math.max(0L, longValue(item.get("replyCount"), 0L));
        Object rawImages = item.get("images");
        if (rawImages instanceof List) {
            java.util.Set<String> seenImages = new java.util.LinkedHashSet<>();
            for (Object imgEntry : (List<?>) rawImages) {
                if (seenImages.size() >= 9) break;
                String rawUrl = extractCommentImageUrl(imgEntry);
                if (rawUrl.isEmpty() || rawUrl.length() > 4096) continue;
                String allowed = allowedUrl(provider, rawUrl);
                if (!allowed.isEmpty()) seenImages.add(allowed);
            }
            comment.images.addAll(seenImages);
        }
        if (allowNestedReplies && item.get("replies") != null) {
            List<Object> rawReplies = boundedList(item.get("replies"), "comment.replies", 20);
            for (Object replyEntry : rawReplies) {
                comment.replies.add(parseCommentItem(provider, map(replyEntry, "comment reply"), false));
            }
        }
        comment.replyCount = Math.max(comment.replyCount, comment.replies.size());
        return comment;
    }

    private static String extractCommentImageUrl(Object entry) {
        if (entry instanceof String) {
            return ((String) entry).trim();
        }
        if (entry instanceof Map) {
            Map<?, ?> obj = (Map<?, ?>) entry;
            for (String key : new String[]{"originUrl", "url", "picUrl", "pcSquareUrl"}) {
                Object val = obj.get(key);
                if (val instanceof String) {
                    String s = ((String) val).trim();
                    if (!s.isEmpty()) return s;
                }
            }
        }
        return "";
    }

    private static String requiredOperation(String value) {
        String operation = value != null ? value.trim() : "";
        if (!("add".equals(operation) || "remove".equals(operation)
                || "delete".equals(operation) || "subscribe".equals(operation)
                || "unsubscribe".equals(operation))) {
            throw new IllegalArgumentException("unsupported playlist operation: " + operation);
        }
        return operation;
    }

    private static boolean successValue(Object raw) {
        if (raw instanceof Boolean) return (Boolean) raw;
        if (raw instanceof Map) {
            Object success = ((Map<?, ?>) raw).get("success");
            return Boolean.TRUE.equals(success);
        }
        return false;
    }

    private String allowedUrl(String provider, String url) {
        return url.isEmpty() || hostApi.allowsReturnedUrl(provider, url) ? url : "";
    }

    private static String qualify(String provider, MediaKind kind, Object nativeId) {
        String value;
        if (nativeId instanceof Number) {
            Number number = (Number) nativeId;
            double d = number.doubleValue();
            value = d == Math.rint(d) ? Long.toString(number.longValue()) : number.toString();
        } else {
            value = requiredString(nativeId, kind.wireName() + ".id");
        }
        return MediaId.of(provider, kind, value).toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object raw, String label) {
        if (!(raw instanceof Map)) throw new PluginExecutionException(label + " must be an object");
        return (Map<String, Object>) raw;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object raw, String label) {
        if (!(raw instanceof List)) throw new PluginExecutionException(label + " must be an array");
        return (List<Object>) raw;
    }

    private static List<Object> boundedList(Object raw, String label, int maximum) {
        List<Object> values = list(raw, label);
        if (values.size() > maximum) {
            throw new PluginExecutionException(label + " exceeds " + maximum + " items");
        }
        return values;
    }

    private static String requiredString(Object raw, String label) {
        String value = optionalString(raw);
        if (value.isEmpty()) throw new PluginExecutionException(label + " is empty");
        return value;
    }

    private static String optionalString(Object raw) {
        return raw != null ? String.valueOf(raw) : "";
    }

    private static String boundedString(Object raw, int maximum, String label,
                                        boolean required) {
        String value = optionalString(raw);
        if (required && value.isEmpty()) throw new PluginExecutionException(label + " is empty");
        if (value.length() > maximum) throw new PluginExecutionException(label + " is too long");
        return value;
    }

    private static long boundedLong(Object raw, long minimum, long maximum, String label) {
        if (raw == null) return minimum;
        if (!(raw instanceof Number)) throw new PluginExecutionException(label + " must be a number");
        long value = ((Number) raw).longValue();
        if (value < minimum || value > maximum) {
            throw new PluginExecutionException(label + " is out of range");
        }
        return value;
    }

    private static long longValue(Object raw, long fallback) {
        return raw instanceof Number ? ((Number) raw).longValue() : fallback;
    }
}
