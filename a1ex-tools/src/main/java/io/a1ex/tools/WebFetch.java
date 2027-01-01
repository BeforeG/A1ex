package io.a1ex.tools;

import io.a1ex.common.error.*;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.*;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.core5.util.Timeout;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import java.net.*;
import java.io.*;
import java.util.Locale;

public final class WebFetch {
    private WebFetch() {}

    private static void validate(InetAddress address) {
        byte[] b = address.getAddress();
        int a = b[0] & 255;
        int second = b[1] & 255;
        boolean reserved = b.length == 4
                ? a == 0 || a >= 224 || a == 100 && second >= 64 && second <= 127
                    || a == 198 && (second == 18 || second == 19)
                    || a == 192 && second == 0 || a == 203 && second == 0 && b[2] == 113
                : (a & 0xe0) != 0x20 || a == 32 && (second == 2 || second == 1 && b[2] == 0);
        if (reserved || address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            throw new SecurityViolationException("Only public web addresses are allowed");
        }
    }

    public static InetAddress[] publicAddresses(String host) throws UnknownHostException {
        var addresses = InetAddress.getAllByName(host);
        for (var address : addresses) validate(address);
        return addresses;
    }

    public static String fetch(String url) throws IOException {
        var doc = document(url);
        doc.select("script, style, noscript, iframe, nav").remove();
        return doc.text();
    }

    public static Document document(String url) throws IOException {
        var uri = URI.create(url);
        if (uri.getHost() == null || uri.getUserInfo() != null ||
                !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
            throw new SecurityViolationException("Expected public HTTP(S) URL");
        }
        publicAddresses(uri.getHost());
        // The connector itself must validate the addresses it dials, even after DNS changes.
        var pool = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(new SystemDefaultDnsResolver() {
                    @Override public InetAddress[] resolve(String host) throws UnknownHostException {
                        return publicAddresses(host);
                    }
                }).setDefaultConnectionConfig(ConnectionConfig.custom().setConnectTimeout(Timeout.ofSeconds(5))
                        .setSocketTimeout(Timeout.ofSeconds(8)).build()).build();
        try (var client = HttpClients.custom().setConnectionManager(pool).disableRedirectHandling()
                .disableAutomaticRetries().disableCookieManagement().build()) {
            return client.execute(new HttpGet(uri), response -> {
                if (response.getCode() != 200 || response.getEntity() == null) throw new IOException("Fetch failed");
                String type = response.getEntity().getContentType();
                if (type != null && !type.toLowerCase(Locale.ROOT).startsWith("text/")) throw new IOException("Not text");
                var data = response.getEntity().getContent().readNBytes(1048577);
                if (data.length > 1048576) throw new IOException("Page too large");
                return Jsoup.parse(new ByteArrayInputStream(data), null, url);
            });
        }
    }
}
