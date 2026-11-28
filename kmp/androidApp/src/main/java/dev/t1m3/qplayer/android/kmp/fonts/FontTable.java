package dev.t1m3.qplayer.android.kmp.fonts;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Font files by family name (case-insensitive), each face with the weight it reports. */
final class FontTable {

    private static final class Face {
        final File file;
        final int weight;

        Face(File file, int weight) {
            this.file = file;
            this.weight = weight;
        }
    }

    // family (lower-cased) -> faces, and the display name to show for it.
    private final Map<String, List<Face>> faces = new LinkedHashMap<>();
    private final Map<String, String> displayNames = new LinkedHashMap<>();

    void add(File file, OpenTypeFace face) {
        String key = face.family.toLowerCase(Locale.ROOT);
        displayNames.putIfAbsent(key, face.family);
        List<Face> row = faces.get(key);
        if (row == null) {
            row = new ArrayList<>();
            faces.put(key, row);
        }
        row.add(new Face(file, face.weight));
    }

    String[] families() {
        return displayNames.values().toArray(new String[0]);
    }

    /** The face of {@code family} whose weight is nearest {@code weight}, or null. */
    File nearest(String family, int weight) {
        if (family == null || family.isEmpty()) return null;
        List<Face> row = faces.get(family.toLowerCase(Locale.ROOT));
        if (row == null || row.isEmpty()) return null;
        Face best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Face face : row) {
            int distance = Math.abs(face.weight - weight);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = face;
            }
        }
        return best != null ? best.file : null;
    }
}
