package dev.t1m3.qplayer.artwork;

import com.google.gson.*;

/** Apple catalog metadata only. Artist IDs belong to Apple, never to the music provider. */
public final class AppleArtistArtwork {
    private AppleArtistArtwork() {}
    public static final class Artwork {
        public final String id, name, logo, image, video, preview;
        public Artwork(String id, String name, String logo, String image, String video, String preview) {
            this.id=id; this.name=name; this.logo=logo; this.image=image; this.video=video; this.preview=preview;
        }
    }
    public static String artistId(String json, String name) {
        JsonArray rows = obj(obj(parse(json), "results"), "artists").getAsJsonArray("data");
        if (rows == null || AppleMotionArtwork.normalize(name).isEmpty()) return "";
        String best=""; double score=.89;
        for (JsonElement row : rows) {
            if (!row.isJsonObject()) continue;
            JsonObject item=row.getAsJsonObject();
            double match=AppleMotionArtwork.similarity(name, str(obj(item,"attributes"),"name"));
            if (match>score) { best=str(item,"id"); score=match; }
        }
        return best.matches("[0-9]+") ? best : "";
    }
    public static Artwork parseArtist(String json, String id) {
        JsonArray rows=parse(json).getAsJsonArray("data");
        if (rows == null) return null;
        for (JsonElement row : rows) {
            if (!row.isJsonObject()) continue;
            JsonObject item=row.getAsJsonObject();
            if (!id.equals(str(item,"id"))) continue;
            JsonObject attrs=obj(item,"attributes");
            JsonObject logo=obj(obj(attrs,"editorialArtwork"),"musicContentColorLogoTrimmed");
            String logoUrl=image(logo,1000,true), staticImage=image(obj(attrs,"artwork"),1200,false);
            JsonObject videos=obj(attrs,"editorialVideo");
            String video="",preview="";
            for (String key : new String[]{"motionArtistFullscreen16x9","motionArtistWide16x9","motionArtistSquare1x1"}) {
                JsonObject node=obj(videos,key);
                String candidate=safe(str(node,"video"));
                if (candidate.isEmpty()) continue;
                video=candidate; preview=image(obj(node,"previewFrame"),1200,false); break;
            }
            return new Artwork(id,str(attrs,"name"),logoUrl,staticImage,video,preview);
        }
        return null;
    }
    private static String image(JsonObject node, int width, boolean png) {
        int w=integer(node,"width"), h=integer(node,"height");
        int height=w>0 && h>0 ? Math.max(1,Math.min(2000,(int)Math.round((double)width*h/w))) : width;
        String url=str(node,"url").replace("{w}",""+width).replace("{h}",""+height)
                .replace("{f}",png ? "png" : "jpg");
        // Apple exposes a JPEG template for this transparent editorial PNG.
        if (png) url=url.replaceAll("(?i)\\.(?:jpg|jpeg|webp)(?=\\?|$)",".png");
        return safe(url);
    }
    private static int integer(JsonObject o,String key) { try { return o.get(key).getAsInt(); } catch(RuntimeException e) { return 0; } }
    private static String safe(String url) { return AppleMotionArtwork.isAppleHttps(url) ? url : ""; }
    static JsonObject parse(String json) { try { return JsonParser.parseString(json).getAsJsonObject(); } catch(RuntimeException e) { return new JsonObject(); } }
    static JsonObject obj(JsonObject o,String key) { JsonElement v=o.get(key); return v!=null && v.isJsonObject() ? v.getAsJsonObject() : new JsonObject(); }
    static String str(JsonObject o,String key) { JsonElement v=o.get(key); return v!=null && v.isJsonPrimitive() ? v.getAsString() : ""; }
}
