package com.sfi.matrix.boot.starter.protection.identity;

import com.sfi.matrix.boot.core.identity.LoginContext;

import javax.servlet.http.HttpServletRequest;

/**
 * 请求身份解析：登录用户 &gt; 网关注入的 X-Account-Id &gt; 客户端 IP。
 *
 * <p>登录身份来自 core 的 {@link LoginContext}（最先取，最可信），网关 header 作为
 * 「网关已清洗身份」部署模式的回落，IP 最后兜底。带前缀（acct:/hdr:/ip:）避免
 * 不同来源的同一字面值互相污染幂等/限流键。core 是无条件依赖，身份容器恒在场，
 * 无需条件装配或反射隔离。</p>
 *
 * @author lianghang
 */
public class RequestIdentity {

    /** 解析请求身份；请求本身无来源信息时返回 null（调用方自行放行）。 */
    public String resolve(HttpServletRequest request) {
        Long accountId = LoginContext.currentAccountIdOrNull();
        if (accountId != null) {
            return "acct:" + accountId;
        }
        String header = request.getHeader("X-Account-Id");
        if (header != null && !header.isEmpty()) {
            return "hdr:" + header;
        }
        String ip = clientIp(request);
        return ip == null ? null : "ip:" + ip;
    }

    /** 客户端 IP：X-Forwarded-For 首段 &gt; X-Real-IP &gt; remoteAddr。 */
    public static String clientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isEmpty() && !"unknown".equalsIgnoreCase(ip)) {
            int idx = ip.indexOf(',');
            return idx > 0 ? ip.substring(0, idx).trim() : ip.trim();
        }
        ip = request.getHeader("X-Real-IP");
        if (ip != null && !ip.isEmpty()) {
            return ip;
        }
        return request.getRemoteAddr();
    }
}
