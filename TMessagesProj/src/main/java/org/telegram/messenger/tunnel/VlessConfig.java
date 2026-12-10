package org.telegram.messenger.tunnel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一条 vless 链接解析后的不可变模型。刻意只描述"用户给了什么"，
 * 不掺内核细节（内核 JSON 由 {@link KernelConfigBuilder} 负责）。
 *
 * 风格对齐项目里已有的 {@code org.telegram.utils.proxy.ProxySettings}：builder + final 字段。
 */
public final class VlessConfig {

    public enum Security { NONE, TLS, REALITY }

    public enum Network { TCP, WS, GRPC }

    private final String uuid;
    private final String server;
    private final int port;
    private final String flow;
    private final Security security;
    private final Network network;
    private final String sni;
    private final String fingerprint;
    private final String publicKey;
    private final String shortId;
    private final String spiderX;
    private final String wsPath;
    private final String wsHost;
    private final String grpcServiceName;
    private final List<String> alpn;
    private final boolean allowInsecure;
    private final String name;

    private VlessConfig(Builder b) {
        uuid = b.uuid;
        server = b.server;
        port = b.port;
        flow = b.flow;
        security = b.security;
        network = b.network;
        sni = b.sni;
        fingerprint = b.fingerprint;
        publicKey = b.publicKey;
        shortId = b.shortId;
        spiderX = b.spiderX;
        wsPath = b.wsPath;
        wsHost = b.wsHost;
        grpcServiceName = b.grpcServiceName;
        alpn = Collections.unmodifiableList(new ArrayList<>(b.alpn));
        allowInsecure = b.allowInsecure;
        name = b.name;
    }

    public static Builder builder() {
        return new Builder();
    }

    public String getUuid() { return uuid; }
    public String getServer() { return server; }
    public int getPort() { return port; }
    public String getFlow() { return flow; }
    public Security getSecurity() { return security; }
    public Network getNetwork() { return network; }
    public String getSni() { return sni; }
    public String getFingerprint() { return fingerprint; }
    public String getPublicKey() { return publicKey; }
    public String getShortId() { return shortId; }
    public String getSpiderX() { return spiderX; }
    public String getWsPath() { return wsPath; }
    public String getWsHost() { return wsHost; }
    public String getGrpcServiceName() { return grpcServiceName; }
    public List<String> getAlpn() { return alpn; }
    public boolean isAllowInsecure() { return allowInsecure; }
    public String getName() { return name; }

    /**
     * 用一个已解析好的 IP 替换服务器地址（用于"域名先走 DoH 解析"的场景）。
     * Sni 不受影响 —— Reality/TLS 的 serverName 和连接地址本来就是两件事。
     */
    public VlessConfig withServerAddress(String address) {
        Builder b = new Builder();
        b.uuid = uuid;
        b.server = address;
        b.port = port;
        b.flow = flow;
        b.security = security;
        b.network = network;
        b.sni = sni;
        b.fingerprint = fingerprint;
        b.publicKey = publicKey;
        b.shortId = shortId;
        b.spiderX = spiderX;
        b.wsPath = wsPath;
        b.wsHost = wsHost;
        b.grpcServiceName = grpcServiceName;
        b.alpn = new ArrayList<>(alpn);
        b.allowInsecure = allowInsecure;
        b.name = name;
        return new VlessConfig(b);
    }

    /** 用于日志/UI 展示，绝不包含 uuid 与公钥。 */
    public String describe() {
        return String.format("%s:%d %s/%s%s",
                server, port,
                security.name().toLowerCase(),
                network.name().toLowerCase(),
                name.isEmpty() ? "" : " (" + name + ")");
    }

    public static final class Builder {
        String uuid = "";
        String server = "";
        int port;
        String flow = "";
        Security security = Security.NONE;
        Network network = Network.TCP;
        String sni = "";
        String fingerprint = "";
        String publicKey = "";
        String shortId = "";
        String spiderX = "";
        String wsPath = "";
        String wsHost = "";
        String grpcServiceName = "";
        List<String> alpn = new ArrayList<>();
        boolean allowInsecure;
        String name = "";

        public Builder setUuid(String v) { uuid = v; return this; }
        public Builder setServer(String v) { server = v; return this; }
        public Builder setPort(int v) { port = v; return this; }
        public Builder setFlow(String v) { flow = v; return this; }
        public Builder setSecurity(Security v) { security = v; return this; }
        public Builder setNetwork(Network v) { network = v; return this; }
        public Builder setSni(String v) { sni = v; return this; }
        public Builder setFingerprint(String v) { fingerprint = v; return this; }
        public Builder setPublicKey(String v) { publicKey = v; return this; }
        public Builder setShortId(String v) { shortId = v; return this; }
        public Builder setSpiderX(String v) { spiderX = v; return this; }
        public Builder setWsPath(String v) { wsPath = v; return this; }
        public Builder setWsHost(String v) { wsHost = v; return this; }
        public Builder setGrpcServiceName(String v) { grpcServiceName = v; return this; }
        public Builder setAlpn(List<String> v) { alpn = v == null ? new ArrayList<>() : new ArrayList<>(v); return this; }
        public Builder setAllowInsecure(boolean v) { allowInsecure = v; return this; }
        public Builder setName(String v) { name = v; return this; }

        public VlessConfig build() {
            return new VlessConfig(this);
        }
    }
}
