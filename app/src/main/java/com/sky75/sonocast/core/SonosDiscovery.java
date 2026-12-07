package com.sky75.sonocast.core;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Finds Sonos players with SSDP and reads their room names. */
public final class SonosDiscovery {

    public static final String ST = "urn:schemas-upnp-org:device:ZonePlayer:1";

    private SonosDiscovery() { }

    public static List<SonosDevice> discover(int timeoutMs) throws IOException {
        return discover(InetAddress.getByName("239.255.255.250"), 1900, timeoutMs);
    }

    /** Target is configurable so the logic can be tested against a fake responder. */
    public static List<SonosDevice> discover(InetAddress target, int port, int timeoutMs) throws IOException {
        Map<String, String> locations = new LinkedHashMap<>(); // host -> location URL
        String msg = "M-SEARCH * HTTP/1.1\r\n"
                + "HOST: 239.255.255.250:1900\r\n"
                + "MAN: \"ssdp:discover\"\r\n"
                + "MX: 1\r\n"
                + "ST: " + ST + "\r\n\r\n";
        byte[] out = msg.getBytes(StandardCharsets.US_ASCII);
        try (DatagramSocket sock = new DatagramSocket()) {
            sock.setSoTimeout(250);
            long end = System.currentTimeMillis() + timeoutMs;
            int sends = 0;
            long nextSend = 0;
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() < end) {
                if (sends < 3 && System.currentTimeMillis() >= nextSend) {
                    sock.send(new DatagramPacket(out, out.length, target, port));
                    sends++;
                    nextSend = System.currentTimeMillis() + 400;
                }
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    sock.receive(p);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                String resp = new String(p.getData(), 0, p.getLength(), StandardCharsets.US_ASCII);
                String loc = parseLocation(resp);
                if (loc == null || !isSonos(resp)) continue;
                String host = hostOf(loc);
                if (host != null && !locations.containsKey(host)) locations.put(host, loc);
            }
        }
        List<SonosDevice> result = new ArrayList<>();
        for (Map.Entry<String, String> e : locations.entrySet()) {
            result.add(describe(e.getKey(), e.getValue()));
        }
        return result;
    }

    /** Reads room name / model for a host. Works for manual IP entry too. */
    public static SonosDevice describe(String host) {
        return describe(host, "http://" + host + ":1400/xml/device_description.xml");
    }

    static SonosDevice describe(String host, String location) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(location).openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            String xml = SonosController.readAll(c.getInputStream());
            c.disconnect();
            return parseDescription(host, xml);
        } catch (IOException e) {
            return new SonosDevice(host, null, null, null);
        }
    }

    static SonosDevice parseDescription(String host, String xml) {
        String room = SonosController.tag(xml, "roomName");
        String model = SonosController.tag(xml, "displayName");
        if (model == null) model = SonosController.tag(xml, "modelName");
        String udn = SonosController.tag(xml, "UDN");
        String uuid = udn == null ? null : udn.trim().replaceFirst("^uuid:", "");
        return new SonosDevice(host, room == null ? null : SonosController.unesc(room.trim()),
                model == null ? null : SonosController.unesc(model.trim()), uuid);
    }

    static String parseLocation(String resp) {
        for (String line : resp.split("\r?\n")) {
            int i = line.indexOf(':');
            if (i > 0 && line.substring(0, i).trim().equalsIgnoreCase("LOCATION")) {
                return line.substring(i + 1).trim();
            }
        }
        return null;
    }

    static boolean isSonos(String resp) {
        String r = resp.toLowerCase(Locale.ROOT);
        return r.contains("zoneplayer") || r.contains("sonos");
    }

    static String hostOf(String url) {
        try { return new URL(url).getHost(); } catch (IOException e) { return null; }
    }
}
