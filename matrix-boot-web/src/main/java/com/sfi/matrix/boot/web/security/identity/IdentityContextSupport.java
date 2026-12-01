package com.sfi.matrix.boot.web.security.identity;

import com.sfi.matrix.boot.core.accesslog.AccessIdentity;
import com.sfi.matrix.boot.core.accesslog.AccessLogAttributes;
import com.sfi.matrix.boot.core.identity.LoginContext;
import com.sfi.matrix.boot.core.identity.LoginUser;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 认证组件共用的身份装配工具：登录用户写入 LoginContext 与 SecurityContext
 * 双轨、请求结束时强制清理、token 提取。各认证组件
 * 认证成功后统一经本类归一化，授权层（URL 权限拦截器）只认 LoginContext。
 *
 * @author lianghang
 */
public final class IdentityContextSupport {

    private IdentityContextSupport() {
    }

    /**
     * HTTP 请求的身份装配：在 {@link #applyUser(LoginUser)} 基础上，
     * 同步写一份与认证实现无关的身份快照到 request attribute——访问日志 Filter 位于
     * Security 链外层，后置时 LoginContext 已清理，只能从 attribute 读身份。
     */
    public static void applyUser(LoginUser user, HttpServletRequest request) {
        applyUser(user);
        String username = user.getDisplayName() == null ? user.getAccountNo() : user.getDisplayName();
        String userType = user.getAccountType() == null ? null : user.getAccountType().name();
        request.setAttribute(AccessLogAttributes.IDENTITY, new AccessIdentity(
                user.getAccountId(), username, userType, user.getTenantId(), user.getDeviceId()));
    }

    /** 登录用户装入上下文：LoginContext + SecurityContext（角色自动补 ROLE_ 前缀）。 */
    public static void applyUser(LoginUser user) {
        LoginContext.set(user);
        List<SimpleGrantedAuthority> authorities = new ArrayList<>();
        Set<String> roles = user.getRoles();
        if (roles != null) {
            for (String role : roles) {
                authorities.add(new SimpleGrantedAuthority(
                        role.startsWith("ROLE_") ? role : "ROLE_" + role));
            }
        }
        Set<String> permissions = user.getPermissions();
        if (permissions != null) {
            for (String p : permissions) {
                authorities.add(new SimpleGrantedAuthority(p));
            }
        }
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(user, null, authorities);
        authentication.setDetails(user);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    /** 请求结束强制清理，防线程复用串号。 */
    public static void clear() {
        LoginContext.clear();
        SecurityContextHolder.clearContext();
    }

    /** token 提取：Authorization: Bearer xxx 优先，其次 X-Token。 */
    public static String extractToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return request.getHeader("X-Token");
    }
}
