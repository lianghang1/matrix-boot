package com.sfi.matrix.boot.starter.security.apicrypto.support;

import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.Arrays;

/**
 * 从 MethodParameter 解析接口的完整请求路径（类级 + 方法级 @RequestMapping），
 * 供 global 模式的路径排除判定使用。
 *
 * @author lianghang
 */
final class RequestMappingPathResolver {

    private RequestMappingPathResolver() {
    }

    static String resolve(MethodParameter parameter) {
        if (parameter == null || parameter.getMethod() == null) {
            return null;
        }
        RequestMapping classMapping = AnnotatedElementUtils.findMergedAnnotation(
                parameter.getContainingClass(), RequestMapping.class);
        RequestMapping methodMapping = AnnotatedElementUtils.findMergedAnnotation(
                parameter.getMethod(), RequestMapping.class);

        String classPath = firstPath(classMapping);
        String methodPath = firstPath(methodMapping);
        String path = join(classPath, methodPath);
        return path.isEmpty() ? null : path;
    }

    private static String firstPath(RequestMapping mapping) {
        if (mapping == null) {
            return "";
        }
        String[] paths = mapping.value().length > 0 ? mapping.value() : mapping.path();
        return paths.length > 0 ? paths[0] : "";
    }

    private static String join(String a, String b) {
        if (a.isEmpty()) {
            return normalize(b);
        }
        if (b.isEmpty()) {
            return normalize(a);
        }
        return normalize(a + "/" + b);
    }

    private static String normalize(String path) {
        return "/" + Arrays.stream(path.split("/"))
                .filter(s -> !s.isEmpty())
                .reduce((x, y) -> x + "/" + y)
                .orElse("");
    }
}
