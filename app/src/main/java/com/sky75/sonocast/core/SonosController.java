package com.sky75.sonocast.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** UPnP/SOAP control of a Sonos player on port 1400. */
public final class SonosController {

    public static final class SonosException extends IOException {
        public final int code;
        SonosException(int code, String msg) { super(msg); this.code = code; }
    }

    private static final String AVT = "urn:schemas-upnp-org:service:AVTransport:1";
    private static final String RC = "urn:schemas-upnp-org:service:RenderingControl:1";
    private static final String ZGT = "urn:schemas-upnp-org:service:ZoneGroupTopology:1";

    private final String host;
    private final int port;

    public SonosController(String host) { this(host, 1400); }

    public SonosController(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public String getHost() { return host; }

    // ---------- playback ----------

    public void playStream(String uri, String title) throws IOException {
        String didl = "<DIDL-Lite xmlns:dc=\"http://purl.org/dc/elements/1.1/\" "
                + "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" "
                + "xmlns:r=\"urn:schemas-rinconnetworks-com:metadata-1-0/\" "
                + "xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\">"
                + "<item id=\"sonocast\" parentID=\"0\" restricted=\"1\">"
                + "<dc:title>" + esc(title) + "</dc:title>"
                + "<upnp:class>object.item.audioItem.audioBroadcast</upnp:class>"
                + "<res protocolInfo=\"http-get:*:audio/wav:*\">" + esc(uri) + "</res>"
                + "</item></DIDL-Lite>";
        soap("/MediaRenderer/AVTransport/Control", AVT, "SetAVTransportURI",
                "<InstanceID>0</InstanceID><CurrentURI>" + esc(uri) + "</CurrentURI>"
                        + "<CurrentURIMetaData>" + esc(didl) + "</CurrentURIMetaData>");
        play();
    }

    public void play() throws IOException {
        soap("/MediaRenderer/AVTransport/Control", AVT, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>");
    }

    public void stop() throws IOException {
        soap("/MediaRenderer/AVTransport/Control", AVT, "Stop", "<InstanceID>0</InstanceID>");
    }

    public String getTransportState() throws IOException {
        String r = soap("/MediaRenderer/AVTransport/Control", AVT, "GetTransportInfo", "<InstanceID>0</InstanceID>");
        return tag(r, "CurrentTransportState");
    }

    public String getCurrentUri() throws IOException {
        String r = soap("/MediaRenderer/AVTransport/Control", AVT, "GetMediaInfo", "<InstanceID>0</InstanceID>");
        String u = tag(r, "CurrentURI");
        return u == null ? null : unesc(u);
    }

    // ---------- volume ----------

    public int getVolume() throws IOException {
        String r = soap("/MediaRenderer/RenderingControl/Control", RC, "GetVolume",
                "<InstanceID>0</InstanceID><Channel>Master</Channel>");
        String v = tag(r, "CurrentVolume");
        try { return v == null ? -1 : Integer.parseInt(v.trim()); } catch (NumberFormatException e) { return -1; }
    }

    public void setVolume(int vol) throws IOException {
        int v = Math.max(0, Math.min(100, vol));
        soap("/MediaRenderer/RenderingControl/Control", RC, "SetVolume",
                "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>" + v + "</DesiredVolume>");
    }

    // ---------- groups / stereo pairs ----------

    /**
     * Returns the host of the group coordinator for the given player UUID.
     * A stereo-paired or grouped Play:1 only accepts streams on its coordinator.
     */
    public String findCoordinatorHost(String uuid) throws IOException {
        return findCoordinator(uuid)[0];
    }

    /** {host, uuid} of the coordinator of the group this player belongs to. */
    public String[] findCoordinator(String uuid) throws IOException {
        String[] self = {host, uuid};
        if (uuid == null || uuid.isEmpty()) return self;
        String r = soap("/ZoneGroupTopology/Control", ZGT, "GetZoneGroupState", "");
        String state = tag(r, "ZoneGroupState");
        if (state == null) return self;
        state = unesc(state);
        Matcher g = Pattern.compile("<ZoneGroup\\s[^>]*Coordinator=\"([^\"]+)\"[^>]*>(.*?)</ZoneGroup>", Pattern.DOTALL)
                .matcher(state);
        while (g.find()) {
            String coord = g.group(1);
            String body = g.group(2);
            if (!body.contains("UUID=\"" + uuid + "\"")) continue;
            Matcher m = Pattern.compile("<ZoneGroupMember\\s[^>]*?UUID=\"" + Pattern.quote(coord)
                    + "\"[^>]*?Location=\"http://([^:/\"]+)").matcher(body);
            if (m.find()) return new String[]{m.group(1), coord};
            Matcher m2 = Pattern.compile("<ZoneGroupMember\\s[^>]*?Location=\"http://([^:/\"]+)[^\"]*\"[^>]*?UUID=\""
                    + Pattern.quote(coord) + "\"").matcher(body);
            if (m2.find()) return new String[]{m2.group(1), coord};
        }
        return self;
    }

    /** Make this speaker play whatever the coordinator plays, in sync (party mode). */
    public void joinGroup(String coordinatorUuid) throws IOException {
        soap("/MediaRenderer/AVTransport/Control", AVT, "SetAVTransportURI",
                "<InstanceID>0</InstanceID><CurrentURI>x-rincon:" + esc(coordinatorUuid)
                        + "</CurrentURI><CurrentURIMetaData></CurrentURIMetaData>");
    }

    /** Take this speaker out of any group. */
    public void leaveGroup() throws IOException {
        soap("/MediaRenderer/AVTransport/Control", AVT, "BecomeCoordinatorOfStandaloneGroup",
                "<InstanceID>0</InstanceID>");
    }

    /** The phone's own IP address on the interface that reaches this speaker. */
    public static String localAddressFor(String targetHost) throws IOException {
        try (DatagramSocket s = new DatagramSocket()) {
            s.connect(new InetSocketAddress(InetAddress.getByName(targetHost), 1400));
            InetAddress a = s.getLocalAddress();
            if (a == null || a.isAnyLocalAddress()) throw new IOException("No network route to " + targetHost);
            return a.getHostAddress();
        }
    }

    // ---------- SOAP plumbing ----------

    String soap(String path, String service, String action, String args) throws IOException {
        String body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>"
                + "<u:" + action + " xmlns:u=\"" + service + "\">" + args + "</u:" + action + ">"
                + "</s:Body></s:Envelope>";
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        HttpURLConnection c = (HttpURLConnection) new URL("http://" + host + ":" + port + path).openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(("SetAVTransportURI".equals(action) || "Play".equals(action)) ? 12000 : 6000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"");
        c.setRequestProperty("SOAPACTION", "\"" + service + "#" + action + "\"");
        c.setFixedLengthStreamingMode(data.length);
        try (OutputStream o = c.getOutputStream()) { o.write(data); }
        int code = c.getResponseCode();
        String resp = readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
        c.disconnect();
        if (code >= 400) {
            String ec = tag(resp, "errorCode");
            int n = -1;
            try { if (ec != null) n = Integer.parseInt(ec.trim()); } catch (NumberFormatException ignored) { }
            throw new SonosException(n, describeError(action, n, code));
        }
        return resp;
    }

    static String describeError(String action, int upnpCode, int httpCode) {
        String hint;
        switch (upnpCode) {
            case 701: hint = "transition not available"; break;
            case 714: hint = "speaker rejected the stream format"; break;
            case 800: hint = "speaker is grouped — send to the group coordinator"; break;
            case 402: hint = "invalid arguments"; break;
            default: hint = "HTTP " + httpCode;
        }
        return "Sonos " + action + " failed (" + (upnpCode > 0 ? upnpCode + ", " : "") + hint + ")";
    }

    static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream is = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }

    /** Value of the first element whose local name is {@code name}. */
    public static String tag(String xml, String name) {
        if (xml == null) return null;
        Matcher m = Pattern.compile("<(?:[A-Za-z0-9_]+:)?" + name + "(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_]+:)?" + name + ">",
                Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    public static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    public static String unesc(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&amp;", "&");
    }
}
