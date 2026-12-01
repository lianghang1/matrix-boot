package com.sfi.matrix.boot.data.query.plan;

import cn.zhxu.bs.BeanMeta;
import cn.zhxu.bs.FieldMeta;
import cn.zhxu.bs.MetaResolver;
import cn.zhxu.bs.SqlSnippet;
import cn.zhxu.bs.bean.Cluster;
import cn.zhxu.bs.bean.DbType;
import cn.zhxu.bs.implement.DefaultDbTypeMapper;
import cn.zhxu.bs.implement.DefaultMetaResolver;
import com.sfi.matrix.boot.data.query.plan.annotation.ColumnX;
import com.sfi.matrix.boot.data.query.plan.annotation.FieldTypeX;
import com.sfi.matrix.boot.data.query.plan.annotation.IgnorePropertiesX;
import com.sfi.matrix.boot.data.query.plan.annotation.IgnorePropertyX;
import com.sfi.matrix.boot.data.query.plan.annotation.JoinColumnX;
import com.sfi.matrix.boot.data.query.plan.annotation.JoinTableX;
import com.sfi.matrix.boot.data.query.plan.annotation.TableX;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 查询计划元数据解析器：把 {@code @TableX + @JoinTableX + @ColumnX}
 * 注解在运行时合成为 Bean Searcher {@link BeanMeta}，SQL 由 Bean Searcher 统一生成；
 * 非 {@code @TableX} 计划类委托给默认解析器。
 *
 * <p>字段映射语义：未标注 {@code @ColumnX} 的字段按驼峰转下划线自动映射
 * （主表别名前缀），{@code @IgnorePropertyX / @IgnorePropertiesX} 排除，
 * {@code @FieldTypeX / @FieldTypesX} 覆盖字段数据类型，{@code useIndex} 生成 FORCE INDEX。
 *
 * <p>由 {@code QueryAutoConfiguration} 通过 BeanPostProcessor 挂到
 * BeanSearcher / MapSearcher 上。
 *
 * @author lianghang
 */
public class MatrixMetaResolver implements MetaResolver {

    /** JPA {@code @ColumnX} 注解类（类路径可选，反射加载；无 JPA 环境为 null） */
    private static final Class<? extends java.lang.annotation.Annotation> jpaColumnClass = loadJpaColumnClass();

    /** JPA {@code @Entity} 注解类（类路径可选，反射加载；无 JPA 环境为 null） */
    private static final Class<? extends java.lang.annotation.Annotation> entityAnnotationClass = loadJpaClass("javax.persistence.Entity");

    /** JPA {@code @TableX} 注解类（类路径可选，反射加载；无 JPA 环境为 null） */
    private static final Class<? extends java.lang.annotation.Annotation> entityTableClass = loadJpaClass("javax.persistence.Table");

    @SuppressWarnings("unchecked")
    private static Class<? extends java.lang.annotation.Annotation> loadJpaColumnClass() {
        try {
            return (Class<? extends java.lang.annotation.Annotation>) Class.forName("javax.persistence.Column");
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends java.lang.annotation.Annotation> loadJpaClass(String className) {
        try {
            return (Class<? extends java.lang.annotation.Annotation>) Class.forName(className);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    private final MetaResolver fallback;
    private final Map<Class<?>, BeanMeta<?>> cache = new ConcurrentHashMap<>();

    public MatrixMetaResolver(MetaResolver fallback) {
        this.fallback = fallback;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> BeanMeta<T> resolve(Class<T> beanClass) {
        // @TableX 即计划类标记（计划类即结果类，字段即查询结果字段）
        if (beanClass.isAnnotationPresent(TableX.class)) {
            return (BeanMeta<T>) cache.computeIfAbsent(beanClass, this::synthesize);
        }
        // JPA 实体：按 ORM 列名规则合成元数据（检索过滤字段与建表列名保持一致），如 SysRole
        if (isJpaEntity(beanClass)) {
            return (BeanMeta<T>) cache.computeIfAbsent(beanClass, this::synthesizeEntity);
        }
        return fallback.resolve(beanClass);
    }

    @Override
    public void clearCache() {
        cache.clear();
        fallback.clearCache();
    }

    // ==================== 合成逻辑 ====================

    private BeanMeta<?> synthesize(Class<?> planClass) {
        TableX table = planClass.getAnnotation(TableX.class);
        String mainAlias = table.alias().isEmpty() ? table.name() : table.alias();
        // 具名数据源透传给 BeanMeta：非空时 SQL 执行器按名选库（配合宿主 NamedDataSource Bean），
        // 空串传 null（不绑定，走默认数据源 / @TargetDataSource 的 ThreadLocal 路由）
        String dataSource = table.dataSource().isEmpty() ? null : table.dataSource();

        // 需要忽略的属性（@IgnorePropertyX 字段级 + @IgnorePropertiesX 类级）
        Set<String> ignored = collectIgnored(planClass);
        // @FieldTypeX 覆盖的字段类型
        Map<String, Class<?>> typeOverrides = collectTypeOverrides(planClass);

        BeanMeta<?> beanMeta = new BeanMeta<>(planClass, dataSource,
                new SqlSnippet(buildTables(planClass, table, mainAlias)),
                new SqlSnippet(""), new SqlSnippet(""), new SqlSnippet(""), new SqlSnippet(""),
                true, false, 0, 0, 0);

        DefaultDbTypeMapper dbTypeMapper = new DefaultDbTypeMapper();
        attachFields(beanMeta, mainAlias, planClass, ignored, typeOverrides, dbTypeMapper,
                "QueryPlanX [" + planClass.getName() + "]");
        return beanMeta;
    }

    /** JPA 实体元数据合成：表名取 {@code @TableX.name}（反射读取），缺省驼峰转下划线。 */
    @SuppressWarnings("unchecked")
    private BeanMeta<?> synthesizeEntity(Class<?> entityClass) {
        String table = entityTableName(entityClass);
        BeanMeta<?> beanMeta = new BeanMeta<>(entityClass, null,
                new SqlSnippet(table), new SqlSnippet(""), new SqlSnippet(""),
                new SqlSnippet(""), new SqlSnippet(""), true, false, 0, 0, 0);
        attachFields(beanMeta, table, entityClass,
                java.util.Collections.emptySet(), java.util.Collections.emptyMap(),
                new DefaultDbTypeMapper(), "实体 [" + entityClass.getName() + "]");
        return beanMeta;
    }

    private boolean isJpaEntity(Class<?> beanClass) {
        return entityAnnotationClass != null && beanClass.isAnnotationPresent(entityAnnotationClass);
    }

    /** 实体表名：优先 {@code @TableX.name}，缺省按类名驼峰转下划线（与 Hibernate 命名策略一致）。 */
    private String entityTableName(Class<?> entityClass) {
        if (entityTableClass != null) {
            Annotation table = entityClass.getAnnotation(entityTableClass);
            if (table != null) {
                try {
                    Object name = entityTableClass.getMethod("name").invoke(table);
                    if (name instanceof String && !((String) name).isEmpty()) {
                        return (String) name;
                    }
                } catch (ReflectiveOperationException e) {
                    // 忽略，走缺省命名
                }
            }
        }
        return snakeCase(entityClass.getSimpleName());
    }

    /** 字段遍历与列名映射：JPA 显式列名 > 检索 @ColumnX > 驼峰转下划线。 */
    private void attachFields(BeanMeta<?> beanMeta, String mainAlias, Class<?> clazz,
                              Set<String> ignored, Map<String, Class<?>> typeOverrides,
                              DefaultDbTypeMapper dbTypeMapper, String errorLabel) {
        int mapped = 0;
        for (Field field : allFields(clazz)) {
            String property = field.getName();
            if (ignored.contains(property)) {
                continue;
            }
            ColumnX column = field.getAnnotation(ColumnX.class);
            String prefix = column != null && !column.table().isEmpty() ? column.table() : mainAlias;
            String columnExpr;
            // JPA 实体的显式列名优先（如 SysRole.code -> role_code），保证检索 SQL 与 ORM 建表一致；
            // 经反射读取——本模块不依赖 JPA，类路径无 javax.persistence 时跳过
            String jpaColumnName = jpaColumnNameOf(field);
            if (jpaColumnName != null) {
                columnExpr = jpaColumnName;
            } else if (column != null && (!column.name().isEmpty() || !column.value().isEmpty())) {
                columnExpr = !column.name().isEmpty() ? column.name() : column.value();
            } else {
                // 自动映射：驼峰转下划线
                columnExpr = snakeCase(property);
            }
            String fieldSql = columnExpr.contains(".") || hasSqlKeyword(columnExpr)
                    ? columnExpr : prefix + "." + columnExpr;

            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            Class<? extends cn.zhxu.bs.FieldOp>[] noOps = new Class[0];
            Class<?> declaredType = typeOverrides.getOrDefault(property, field.getType());
            DbType dbType = dbTypeMapper.map(declaredType);
            FieldMeta fieldMeta = new FieldMeta(beanMeta, property, field,
                    new SqlSnippet(fieldSql), property, true, noOps, dbType, Cluster.AUTO);
            beanMeta.addFieldMeta(fieldMeta);
            mapped++;
        }
        if (mapped == 0) {
            throw new IllegalStateException(errorLabel
                    + " 没有任何可映射字段，请检查 @ColumnX / @IgnorePropertyX 配置");
        }
    }

    /**
     * 主表 + 关联表 → Bean Searcher tables 片段：
     * {@code t_order o FORCE INDEX(idx_xxx) left join t_dept d on (d.dept_id = o.id)}
     */
    private String buildTables(Class<?> planClass, TableX table, String mainAlias) {
        // useIndex 生成 FORCE INDEX（MySQL 专有）：计划类绑定的库非 MySQL 系时启动期即失败，避免运行期 SQL 报错
        com.sfi.matrix.boot.core.database.DatabaseType dbType = com.sfi.matrix.boot.data.query.config.DatabaseTypes
                .resolve(table.dataSource().isEmpty() ? null : table.dataSource());
        if (!dbType.isMySqlFamily()) {
            if (!table.useIndex().isEmpty()) {
                throw new IllegalStateException("QueryPlanX [" + planClass.getName()
                        + "] 的 useIndex=" + table.useIndex() + " 依赖 MySQL FORCE INDEX 语法，当前库为 "
                        + dbType + "，请移除 useIndex 或改用数据库原生索引提示");
            }
            for (JoinTableX joinTable : planClass.getAnnotationsByType(JoinTableX.class)) {
                if (!joinTable.useIndex().isEmpty()) {
                    throw new IllegalStateException("QueryPlanX [" + planClass.getName()
                            + "] 关联表 " + joinTable.alias() + " 的 useIndex 依赖 MySQL FORCE INDEX 语法，当前库为 "
                            + dbType + "，请移除");
                }
            }
        }
        StringBuilder tables = new StringBuilder(table.name());
        if (!table.alias().isEmpty()) {
            tables.append(' ').append(table.alias());
        }
        if (!table.useIndex().isEmpty()) {
            tables.append(" FORCE INDEX(").append(table.useIndex()).append(')');
        }
        for (JoinTableX joinTable : planClass.getAnnotationsByType(JoinTableX.class)) {
            String joinTableName = joinTable.schema().isEmpty()
                    ? joinTable.name() : joinTable.schema() + "." + joinTable.name();
            tables.append(' ').append(joinTable.joinType().trim())
                    .append(' ').append(joinTableName)
                    .append(' ').append(joinTable.alias());
            if (!joinTable.useIndex().isEmpty()) {
                tables.append(" FORCE INDEX(").append(joinTable.useIndex()).append(')');
            }
            List<String> conditions = new ArrayList<>();
            for (JoinColumnX jc : joinTable.columns()) {
                if (!jc.sql().isEmpty()) {
                    conditions.add("(" + jc.sql() + ")");
                } else if (!jc.referencedValue().isEmpty()) {
                    conditions.add("(" + joinTable.alias() + "." + jc.name() + " = '" + jc.referencedValue() + "')");
                } else {
                    conditions.add("(" + joinTable.alias() + "." + jc.name()
                            + " = " + mainAlias + "." + jc.referencedColumnName() + ")");
                }
            }
            if (!conditions.isEmpty()) {
                tables.append(" on ").append(String.join(" and ", conditions));
            }
        }
        return tables.toString();
    }

    private Set<String> collectIgnored(Class<?> planClass) {
        Set<String> ignored = new HashSet<>();
        for (Field field : planClass.getDeclaredFields()) {
            if (field.isAnnotationPresent(IgnorePropertyX.class)) {
                ignored.add(field.getName());
            }
        }
        IgnorePropertiesX properties = planClass.getAnnotation(IgnorePropertiesX.class);
        if (properties != null) {
            for (IgnorePropertyX p : properties.value()) {
                ignored.add(p.name());
            }
        }
        return ignored;
    }

    private Map<String, Class<?>> collectTypeOverrides(Class<?> planClass) {
        Map<String, Class<?>> overrides = new HashMap<>();
        FieldTypeX[] fieldTypes = planClass.getAnnotationsByType(FieldTypeX.class);
        for (FieldTypeX fieldType : fieldTypes) {
            overrides.put(fieldType.name(), fieldType.type());
        }
        return overrides;
    }

    private List<Field> allFields(Class<?> clazz) {
        List<Field> fields = new ArrayList<>();
        for (Class<?> c = clazz; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                int mods = field.getModifiers();
                if (Modifier.isStatic(mods) || Modifier.isTransient(mods)) {
                    continue;
                }
                fields.add(field);
            }
        }
        return fields;
    }

    private boolean hasSqlKeyword(String expr) {
        String lower = expr.toLowerCase(Locale.ROOT);
        return lower.contains("count(") || lower.contains("sum(") || lower.contains("max(")
                || lower.contains("min(") || lower.contains("avg(") || lower.contains(" ");
    }

    /** 驼峰转下划线：userName → user_name */
    static String snakeCase(String property) {
        StringBuilder sb = new StringBuilder();
        for (char c : property.toCharArray()) {
            if (Character.isUpperCase(c)) {
                sb.append('_').append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** 类路径存在 JPA 时读取字段 {@code @javax.persistence.Column.name}，否则返回 null。 */
    private String jpaColumnNameOf(java.lang.reflect.Field field) {
        if (jpaColumnClass == null) {
            return null;
        }
        Annotation annotation = field.getAnnotation(jpaColumnClass);
        if (annotation == null) {
            return null;
        }
        try {
            Object name = jpaColumnClass.getMethod("name").invoke(annotation);
            if (name instanceof String && !((String) name).isEmpty()) {
                return (String) name;
            }
        } catch (NoSuchMethodException | IllegalAccessException | java.lang.reflect.InvocationTargetException e) {
            // name() 取不到再试 value()
        }
        try {
            Object value = jpaColumnClass.getMethod("value").invoke(annotation);
            return value instanceof String && !((String) value).isEmpty() ? (String) value : null;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
