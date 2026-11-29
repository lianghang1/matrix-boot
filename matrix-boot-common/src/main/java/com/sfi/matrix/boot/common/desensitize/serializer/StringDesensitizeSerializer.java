package com.sfi.matrix.boot.common.desensitize.serializer;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.ser.ContextualSerializer;
import com.sfi.matrix.boot.common.desensitize.annotation.DesensitizeBy;
import com.sfi.matrix.boot.common.desensitize.handler.DesensitizationHandler;
import com.sfi.matrix.boot.common.util.SpringExpressionUtils;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 脱敏序列化器：字段标注了 {@link DesensitizeBy} 的组合注解时，取注解声明的处理器
 * 对值脱敏后写出；未标注字段走默认序列化，对业务零侵入。
 *
 * <p>对齐芋道 ruoyi-vue-pro 的 {@code StringDesensitizeSerializer}；处理器实例按 Class
 * 缓存（芋道用 hutool Singleton，这里用 JDK {@link ConcurrentHashMap}，不引 hutool）。</p>
 *
 * @author lianghang
 */
@SuppressWarnings("rawtypes")
public class StringDesensitizeSerializer extends JsonSerializer<String> implements ContextualSerializer {

    private static final Map<Class<?>, DesensitizationHandler> HANDLER_CACHE = new ConcurrentHashMap<>();

    private DesensitizationHandler desensitizationHandler;

    public StringDesensitizeSerializer() {
    }

    private StringDesensitizeSerializer(DesensitizationHandler handler) {
        this.desensitizationHandler = handler;
    }

    @Override
    public JsonSerializer<?> createContextual(SerializerProvider prov, BeanProperty property)
            throws com.fasterxml.jackson.databind.JsonMappingException {
        if (property == null) {
            return prov.findNullValueSerializer(null);
        }
        DesensitizeBy by = property.getAnnotation(DesensitizeBy.class);
        if (by == null || !String.class.equals(property.getType().getRawClass())) {
            return prov.findValueSerializer(property.getType(), property);
        }
        DesensitizationHandler handler = HANDLER_CACHE.computeIfAbsent(by.handler(), this::newHandler);
        return new StringDesensitizeSerializer(handler);
    }

    private DesensitizationHandler newHandler(Class<?> type) {
        try {
            java.lang.reflect.Constructor<?> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return (DesensitizationHandler) ctor.newInstance();
        } catch (Exception ex) {
            throw new IllegalStateException("无法实例化脱敏处理器: " + type.getName(), ex);
        }
    }

    @Override
    public void serialize(String value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
        if (value == null || value.isEmpty()) {
            gen.writeString(value);
            return;
        }
        Field field = currentField(gen);
        if (field == null) {
            gen.writeString(value);
            return;
        }
        for (Annotation annotation : field.getAnnotations()) {
            if (annotation.annotationType().isAnnotationPresent(DesensitizeBy.class)) {
                // 阶段 3：disable 表达式求值为 true 时跳过脱敏（如 @permissionChecker.has('xxx')）
                if (isDesensitizeDisabled(annotation)) {
                    gen.writeString(value);
                } else {
                    gen.writeString(desensitizationHandler.desensitize(value, annotation));
                }
                return;
            }
        }
        gen.writeString(value);
    }

    /**
     * disable 表达式求值。安全底线：容器未就绪、表达式异常、结果非严格 true 时一律返回 false，
     * 即保持脱敏——绝不因权限判断失败而泄露明文。
     */
    private boolean isDesensitizeDisabled(Annotation annotation) {
        String disable = desensitizationHandler.getDisable(annotation);
        if (disable == null || disable.trim().isEmpty()) {
            return false;
        }
        try {
            Object result = SpringExpressionUtils.evaluateWithBeans(disable, null);
            return Boolean.TRUE.equals(result);
        } catch (Exception ex) {
            return false;
        }
    }

    /** 取当前正在序列化的字段（芋道用 hutool ReflectUtil，这里用 JDK 反射）。 */
    private Field currentField(JsonGenerator gen) {
        try {
            String name = gen.getOutputContext().getCurrentName();
            Object current = gen.currentValue();
            if (name == null || current == null) {
                return null;
            }
            return findField(current.getClass(), name);
        } catch (Exception ex) {
            return null;
        }
    }

    private Field findField(Class<?> type, String name) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // 继续向上找父类字段
            }
        }
        return null;
    }
}
