package com.limelight;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import org.json.JSONObject;
import java.io.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

/** One offline-only start film per local profile. Neither URL nor filename comes from WebView data. */
final class PrivateBoot {
    static final String KEY = "paired_pc_start";
    static final long LIMIT = 128L * 1024 * 1024;

    static File target(Context app) {
        File dir = Build.VERSION.SDK_INT >= 21 ? app.getNoBackupFilesDir() :
                new File(app.getApplicationInfo().dataDir, "no_backup");
        if (dir == null) throw new IllegalStateException("Kein interner Speicher.");
        int slot = app.getSharedPreferences("profiles", 0).getInt("active", 0);
        return new File(dir, "dolos-boot-" + slot + ".mp4");
    }

    static Uri film(Context app, String mode) {
        if (!"on".equals(mode)) return null;
        try {
            File file = target(app);
            return file.isFile() && file.length() > 0 && file.length() <= LIMIT ? Uri.fromFile(file) : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    static void validate(JSONObject manifest) throws Exception {
        Object size = manifest.opt("size");
        if (!(size instanceof Integer || size instanceof Long) ||
                manifest.getLong("size") < 1 || manifest.getLong("size") > LIMIT ||
                !manifest.optString("sha256").matches("[a-f0-9]{64}") || manifest.has("url")) {
            throw new IOException("Der PC bietet keinen passenden Startfilm an.");
        }
    }

    interface Probe { void check(File file) throws Exception; }

    static void save(InputStream in, JSONObject manifest, File target, Probe probe) throws Exception {
        validate(manifest);
        File dir = target.getParentFile();
        if (dir == null || (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())) {
            throw new IOException("Kein interner Speicher.");
        }
        long size = manifest.getLong("size");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        File tmp = File.createTempFile("start-", ".part", dir);
        try {
            try (FileOutputStream stream = new FileOutputStream(tmp)) {
                if (ConsoleStudio.copy(new DigestInputStream(in, md), stream, size) != size) {
                    throw new IOException("Startfilm unvollst\u00e4ndig.");
                }
                stream.getFD().sync();
            }
            StringBuilder hash = new StringBuilder();
            for (byte b : md.digest()) hash.append(String.format(Locale.US, "%02x", b & 255));
            if (!manifest.getString("sha256").contentEquals(hash)) {
                throw new IOException("Pr\u00fcfsumme des Startfilms stimmt nicht.");
            }
            probe.check(tmp);
            // Same directory: an interrupted transfer or a failed probe never replaces the previous film.
            if (Build.VERSION.SDK_INT >= 26) {
                java.nio.file.Files.move(tmp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } else if (!tmp.renameTo(target)) throw new IOException("Startfilm konnte nicht gespeichert werden.");
        } finally {
            tmp.delete();
        }
    }

    static void checkMovie(File file) throws IOException {
        MediaMetadataRetriever probe = new MediaMetadataRetriever();
        try {
            probe.setDataSource(file.getPath());
            int width = Integer.parseInt(probe.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int height = Integer.parseInt(probe.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            int ms = Integer.parseInt(probe.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if (width <= 0 || height <= 0 || width > 3840 || height > 2160 || ms < 500 || ms > 120000 ||
                    !"video/mp4".equals(probe.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE))) {
                throw new IOException("MP4 mit bis zu zwei Minuten erforderlich.");
            }
        } catch (RuntimeException noMovie) {
            throw new IOException("Der Startfilm ist nicht lesbar.", noMovie);
        } finally { probe.release(); }
    }

    static void fetch(String host, String pin, String token, File target) throws Exception {
        if (host == null || host.isEmpty() || pin == null || pin.isEmpty() || token == null || token.isEmpty()) {
            throw new IOException("Zuerst die PC-Verwaltung koppeln.");
        }
        JSONObject info;
        try {
            info = ControlLink.request(host, "/boot/latest", null, pin, token);
        } catch (Exception notAvailable) {
            throw new IOException("Kein Startfilm erreichbar. Kopplung und Film am PC pr\u00fcfen.", notAvailable);
        }
        validate(info);
        HttpsURLConnection c = ControlLink.connection(host, "/boot/" + info.getString("sha256"), pin);
        try {
            c.setRequestProperty("Authorization", "Bearer " + token);
            if (c.getResponseCode() != 200 || c.getContentLength() != info.getLong("size") ||
                    !"video/mp4".equalsIgnoreCase(c.getContentType())) {
                throw new IOException("Der Film am PC hat sich ge\u00e4ndert. Erneut versuchen.");
            }
            try (InputStream in = c.getInputStream()) {
                save(in, info, target, PrivateBoot::checkMovie);
            }
        } finally { c.disconnect(); }
    }
}
