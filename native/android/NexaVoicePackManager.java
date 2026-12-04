package ai.nexa.personal;

import android.content.Context;
import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Safe, app-private, checksum-first model pack installer.
 *
 * This class installs data archives only. It does not pretend that model files are
 * executable until a compatible inference runtime has been added and successfully loaded.
 */
public final class NexaVoicePackManager {
    private static final long MAX_ARCHIVE_BYTES = 250L * 1024L * 1024L;
    private static final long MAX_UNPACKED_BYTES = 650L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 12000;

    private NexaVoicePackManager() {}

    private static File root(Context context) {
        return new File(context.getFilesDir(), "nexa-voice-packs");
    }

    private static boolean validId(String id) {
        return id != null && id.matches("[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}");
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        InputStream in = new BufferedInputStream(new FileInputStream(file));
        try {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = in.read(buffer)) != -1) digest.update(buffer, 0, count);
        } finally { in.close(); }
        StringBuilder out = new StringBuilder();
        for (byte b : digest.digest()) out.append(String.format(Locale.US, "%02x", b & 0xff));
        return out.toString();
    }

    private static void download(String address, File target) throws Exception {
        URL url = new URL(address);
        if (!"https".equalsIgnoreCase(url.getProtocol())) throw new Exception("Only HTTPS pack URLs are allowed.");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(45000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "NEXA-AI-VoicePack/1.0");
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("Download server returned HTTP " + code + ".");
            long length = connection.getContentLengthLong();
            if (length > MAX_ARCHIVE_BYTES) throw new Exception("Voice pack archive exceeds the 250 MB safety limit.");
            InputStream in = new BufferedInputStream(connection.getInputStream());
            OutputStream out = new BufferedOutputStream(new FileOutputStream(target));
            try {
                byte[] buffer = new byte[32768];
                long total = 0;
                int count;
                while ((count = in.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_ARCHIVE_BYTES) throw new Exception("Voice pack archive exceeded the 250 MB safety limit.");
                    out.write(buffer, 0, count);
                }
            } finally {
                try { in.close(); } catch (Exception ignored) {}
                try { out.close(); } catch (Exception ignored) {}
            }
        } finally { connection.disconnect(); }
    }

    private static void extractSafely(File archive, File destination) throws Exception {
        if (!destination.mkdirs() && !destination.isDirectory()) throw new Exception("Could not create voice pack staging folder.");
        ZipInputStream zip = new ZipInputStream(new BufferedInputStream(new FileInputStream(archive)));
        long unpacked = 0;
        int entries = 0;
        boolean manifestFound = false;
        try {
            ZipEntry entry;
            byte[] buffer = new byte[32768];
            while ((entry = zip.getNextEntry()) != null) {
                entries++;
                if (entries > MAX_ENTRIES) throw new Exception("Voice pack contains too many files.");
                String name = entry.getName();
                if (name == null || name.length() == 0 || name.startsWith("/") || name.startsWith("\\")
                    || name.matches("^[A-Za-z]:.*")) throw new Exception("Unsafe archive path.");
                String normalized = name.replace('\\', '/');
                String[] parts = normalized.split("/");
                for (String part : parts) if ("..".equals(part)) throw new Exception("Unsafe archive path.");
                File out = new File(destination, normalized);
                String base = destination.getCanonicalPath() + File.separator;
                String canonical = out.getCanonicalPath();
                if (!canonical.startsWith(base) && !canonical.equals(destination.getCanonicalPath())) {
                    throw new Exception("Archive attempted to write outside its staging folder.");
                }
                if (entry.isDirectory()) {
                    if (!out.mkdirs() && !out.isDirectory()) throw new Exception("Could not create archive folder.");
                } else {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.mkdirs() && !parent.isDirectory()) throw new Exception("Could not create archive folder.");
                    OutputStream output = new BufferedOutputStream(new FileOutputStream(out));
                    try {
                        int count;
                        while ((count = zip.read(buffer)) != -1) {
                            unpacked += count;
                            if (unpacked > MAX_UNPACKED_BYTES) throw new Exception("Unpacked voice pack exceeds the 650 MB safety limit.");
                            output.write(buffer, 0, count);
                        }
                    } finally { output.close(); }
                    if ("manifest.json".equals(out.getName())) manifestFound = true;
                }
                zip.closeEntry();
            }
        } finally { zip.close(); }
        if (!manifestFound) throw new Exception("Voice pack manifest.json is missing.");
    }

    public static JSONObject install(Context context, String packId, String address, String expectedSha) throws Exception {
        if (!validId(packId)) throw new Exception("Invalid voice pack ID.");
        if (address == null || address.trim().isEmpty()) throw new Exception("A release download URL is required.");
        if (expectedSha == null || !expectedSha.matches("(?i)[a-f0-9]{64}")) throw new Exception("A valid SHA-256 checksum is required.");
        File base = root(context);
        if (!base.exists() && !base.mkdirs()) throw new Exception("Could not create private voice pack storage.");
        File archive = new File(base, packId + ".download");
        File staging = new File(base, packId + ".staging");
        File installed = new File(base, packId);
        deleteTree(staging);
        if (archive.exists()) archive.delete();
        download(address.trim(), archive);
        String actual = sha256(archive);
        if (!actual.equalsIgnoreCase(expectedSha)) {
            archive.delete();
            throw new Exception("SHA-256 verification failed. The downloaded pack was rejected.");
        }
        extractSafely(archive, staging);
        File marker = new File(staging, ".nexa-pack-installed");
        FileOutputStream markerOut = new FileOutputStream(marker);
        try { markerOut.write((packId + "\n" + actual + "\n").getBytes("UTF-8")); }
        finally { markerOut.close(); }
        deleteTree(installed);
        if (!staging.renameTo(installed)) throw new Exception("Could not atomically activate the verified voice pack.");
        archive.delete();
        JSONObject result = new JSONObject();
        result.put("ok", true);
        result.put("packId", packId);
        result.put("sha256", actual);
        result.put("path", installed.getAbsolutePath());
        result.put("installed", true);
        result.put("runtimeLoaded", false);
        result.put("message", "Archive verified and installed. A compatible speech runtime must still load its models before offline voice is available.");
        return result;
    }

    public static JSONObject list(Context context) throws Exception {
        JSONObject result = new JSONObject();
        org.json.JSONArray packs = new org.json.JSONArray();
        File base = root(context);
        File[] children = base.listFiles();
        if (children != null) {
            for (File child : children) {
                if (!child.isDirectory() || !validId(child.getName())) continue;
                File marker = new File(child, ".nexa-pack-installed");
                if (!marker.isFile()) continue;
                JSONObject item = new JSONObject();
                item.put("packId", child.getName());
                item.put("installed", true);
                item.put("runtimeLoaded", false);
                item.put("path", child.getAbsolutePath());
                item.put("bytes", directorySize(child));
                packs.put(item);
            }
        }
        result.put("packs", packs);
        return result;
    }

    public static JSONObject remove(Context context, String packId) throws Exception {
        if (!validId(packId)) throw new Exception("Invalid voice pack ID.");
        File target = new File(root(context), packId);
        boolean existed = target.exists();
        deleteTree(target);
        JSONObject result = new JSONObject();
        result.put("ok", !target.exists());
        result.put("removed", existed);
        result.put("packId", packId);
        return result;
    }

    private static long directorySize(File file) {
        if (file.isFile()) return file.length();
        long total = 0;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) total += directorySize(child);
        return total;
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.delete();
    }
}
