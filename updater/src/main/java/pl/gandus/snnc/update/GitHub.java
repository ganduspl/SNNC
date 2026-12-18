package pl.gandus.snnc.update;

import java.io.*;
import java.net.*;
import java.util.Set;

final class GitHub {
    static final String BASE = "https://github.com/ganduspl/SNNC/releases/";
    static final int MAX_JAR = 32 * 1024 * 1024;
    private static final Set<String> HOSTS = Set.of("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com");
    static byte[] download(String path, int limit) throws IOException {
        URI uri = URI.create(BASE + path);
        for (int redirect = 0; redirect < 6; redirect++) {
            if (!"https".equals(uri.getScheme()) || !HOSTS.contains(uri.getHost()) || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443))
                throw new IOException("Niedozwolony adres pobierania");
            HttpURLConnection conn = (HttpURLConnection)uri.toURL().openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("User-Agent", "SNNC-Updater");
            try {
                int status = conn.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location == null) throw new IOException("Brak Location");
                    uri = uri.resolve(location);
                    continue;
                }
                if (status != 200) throw new IOException("GitHub HTTP " + status);
                if (conn.getContentLengthLong() > limit) throw new IOException("Plik za duzy");
                try (InputStream input = conn.getInputStream()) {
                    byte[] data = input.readNBytes(limit + 1);
                    if (data.length > limit) throw new IOException("Plik za duzy");
                    return data;
                }
            } finally { conn.disconnect(); }
        }
        throw new IOException("Zbyt wiele przekierowan");
    }
}
