package com.sfi.matrix.boot.web.config;

import com.sfi.matrix.boot.core.constant.FilterOrder;
import com.sfi.matrix.boot.core.util.CollUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sfi.matrix.boot.core.util.DateUtils;
import com.sfi.matrix.boot.core.util.JsonUtils;
import com.sfi.matrix.boot.core.accesslog.AccessLogRecorder;
import com.sfi.matrix.boot.web.apicrypto.ApiCryptoProperties;
import com.sfi.matrix.boot.web.async.AsyncExceptionHandler;
import com.sfi.matrix.boot.web.exception.GlobalExceptionHandler;
import com.sfi.matrix.boot.web.log.AccessLogAspect;
import com.sfi.matrix.boot.web.log.AccessLogFilter;
import com.sfi.matrix.boot.web.response.ApiResponseAdvice;
import com.sfi.matrix.boot.web.response.ResponseWrapProperties;
import com.sfi.matrix.boot.web.trace.TraceIdFilter;
import com.sfi.matrix.boot.web.trace.TraceTaskDecorator;
import com.sfi.matrix.boot.web.xss.XssFilter;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.boot.task.TaskExecutorCustomizer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * starter-web 自动装配入口，统一注册 Web 层的基础设施 Bean。
 *
 * <p>覆盖四类横切关注点：traceId 与 XSS 两个全局 Filter、Jackson 序列化规约、
 * 访问日志与异常处理，外加 CORS 与 {@code @Async} 线程池装饰器。Jackson 侧
 * 将 Long 序列化为字符串以规避 JS 精度丢失，时间统一 {@code yyyy-MM-dd HH:mm:ss}、
 * 时区 GMT+8。</p>
 *
 * <p>安全边界默认收紧：XSS 过滤默认开启（可按路径排除），CORS 仅在显式配置
 * {@code allowed-origins} 时生效，禁止全放开。</p>
 *
 * @author lianghang
 */
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableAsync
@EnableConfigurationProperties({WebProperties.class, BizExecutorProperties.class, ResponseWrapProperties.class})
public class WebAutoConfiguration {

    /**
     * Jackson 统一配置：经 postConfigurer 把 {@link JsonUtils#applySharedRules} 全量语义
     * （Long→字符串、时间格式、时区、容错特性）应用到 MVC 全局 mapper——
     * 规则唯一出口在 JsonUtils，防止内部 JSON 与 HTTP 报文两套配置漂移。
     */
    @Bean
    public Jackson2ObjectMapperBuilderCustomizer matrixJacksonCustomizer() {
        return builder -> builder.postConfigurer(JsonUtils::applySharedRules);
    }

    /**
     * 统一响应 Advice：类上的 {@code @ControllerAdvice} 会被业务组件扫描注册；
     * 本 {@code @Bean} 作为 starter 自包含兜底，与扫描实例互斥，永远单实例。
     * 包装默认开启，与接口传输加解密开关解耦——后者仅在请求侧打标后由本 Advice 执行加密。
     */
    @Bean
    @ConditionalOnMissingBean(ApiResponseAdvice.class)
    public ApiResponseAdvice apiResponseAdvice(ObjectMapper objectMapper,
                                               ResponseWrapProperties wrapProperties,
                                               ObjectProvider<ApiCryptoProperties> cryptoProperties) {
        return new ApiResponseAdvice(objectMapper, wrapProperties, cryptoProperties);
    }

    /**
     * @Async 专属池 {@code matrixAsyncExecutor}：经 AsyncConfigurer 显式指定，不依赖
     * Boot 默认 applicationTaskExecutor（后者只要出现任意 Executor Bean 就会退避）。
     * 业务定义同名 Bean 即整体接管。
     */
    @Bean(name = "matrixAsyncExecutor")
    @ConditionalOnMissingBean(name = "matrixAsyncExecutor")
    public ThreadPoolTaskExecutor matrixAsyncExecutor(BizExecutorProperties executorProperties) {
        BizExecutorProperties.Async async = executorProperties.getAsync();
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(async.getCoreSize());
        executor.setMaxPoolSize(async.getMaxSize());
        executor.setQueueCapacity(async.getQueueCapacity());
        executor.setThreadNamePrefix(async.getNamePrefix());
        executor.setTaskDecorator(new TraceTaskDecorator());
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(async.getAwaitTerminationSeconds());
        return executor;
    }

    /**
     * @Async 异常兜底 + 显式执行器：void 方法未捕获异常补齐方法签名与入参记录，
     * 异步任务静默失败可定位；执行器指定 {@code matrixAsyncExecutor}。
     */
    @Bean
    public AsyncConfigurer matrixAsyncConfigurer(ThreadPoolTaskExecutor matrixAsyncExecutor) {
        return new AsyncConfigurer() {
            @Override
            public org.springframework.core.task.AsyncTaskExecutor getAsyncExecutor() {
                return matrixAsyncExecutor;
            }

            @Override
            public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
                return new AsyncExceptionHandler();
            }
        };
    }

    @Bean
    public FilterRegistrationBean<TraceIdFilter> traceIdFilterRegistration(WebProperties properties) {
        FilterRegistrationBean<TraceIdFilter> registration =
                new FilterRegistrationBean<>(new TraceIdFilter(
                        properties.isAccessLogEnabled() && properties.isAccessLogStartLine()));
        registration.setOrder(FilterOrder.TRACE_ID);
        registration.addUrlPatterns("/*");
        registration.setName("traceIdFilter");
        return registration;
    }

    /** XSS 过滤：参数与 body 尖括号转义，紧跟 TraceIdFilter 之后。 */
    @Bean
    @ConditionalOnProperty(prefix = "matrix-boot.web.xss", name = "enabled", havingValue = "true", matchIfMissing = true)
    public FilterRegistrationBean<XssFilter> xssFilterRegistration(WebProperties properties) {
        FilterRegistrationBean<XssFilter> registration =
                new FilterRegistrationBean<>(new XssFilter(properties.getXss().getExcludeUrls()));
        registration.setOrder(FilterOrder.XSS);
        registration.addUrlPatterns("/*");
        registration.setName("xssFilter");
        return registration;
    }

    /**
     * 全局异常处理：类上的 {@code @RestControllerAdvice} 会被业务组件扫描注册；
     * 本 {@code @Bean} 作为 starter 自包含的兜底——仅当业务方扫描范围未覆盖
     * {@code com.sfi.matrix.boot.web.exception} 时才生效。两者互斥，永远单实例，
     * 不再需要 allow-bean-definition-overriding。
     */
    @Bean
    @ConditionalOnMissingBean(GlobalExceptionHandler.class)
    public GlobalExceptionHandler globalExceptionHandler() {
        return new GlobalExceptionHandler();
    }

    @Bean
    @ConditionalOnProperty(prefix = "matrix-boot.web", name = "access-log-enabled", havingValue = "true", matchIfMissing = true)
    public AccessLogAspect accessLogAspect(ObjectMapper objectMapper) {
        return new AccessLogAspect(objectMapper);
    }

    /**
     * 统一访问日志 Filter：一次请求采集一条完整记录，经 {@link AccessLogRecorder} 扩展点落库。
     *
     * <p>order 锁在 API_CRYPTO 之前（最外层）——任何到达 Servlet 的请求（含解密失败）都被采集；
     * 明文由加解密侧写入 request attribute 交付。Recorder 由业务仓实现（缺席时退化为文件纲要日志），
     * 框架不依赖业务实体。关闭后回退到旧的 AccessLogAspect 文件 END 行。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "matrix-boot.web", name = "access-log-filter-enabled", havingValue = "true", matchIfMissing = true)
    public FilterRegistrationBean<AccessLogFilter> accessLogFilterRegistration(
            ObjectMapper objectMapper,
            ObjectProvider<AccessLogRecorder> recorderProvider,
            WebProperties properties) {
        AccessLogFilter filter = new AccessLogFilter(objectMapper, recorderProvider,
                properties.isAccessLogRecordBody(), properties.getAccessLogExcludeUrls());
        FilterRegistrationBean<AccessLogFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(FilterOrder.ACCESS_LOG);
        registration.addUrlPatterns("/*");
        registration.setName("accessLogFilter");
        return registration;
    }

    /**
     * Boot 默认 applicationTaskExecutor 的兜底加固：仅当它真实存在时生效（如业务关闭
     * biz 池且接管 async 池后 Boot 池可能仍在），保证装饰器与有界队列不缺席。
     */
    @Bean
    public TaskExecutorCustomizer traceTaskExecutorCustomizer(BizExecutorProperties executorProperties) {
        return taskExecutor -> {
            taskExecutor.setTaskDecorator(new TraceTaskDecorator());
            taskExecutor.setQueueCapacity(executorProperties.getAsync().getQueueCapacity());
            taskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        };
    }

    /**
     * 业务并行池：service 方法内需要多线程时直接注入使用（按名注入保证唯一）。
     *
     * <p>预置四件事：TraceTaskDecorator（TTL 上下文 + MDC traceId 透传）、有界队列、
     * CallerRunsPolicy（队列打满时任务回落到提交线程执行，背压且不丢任务）、
     * 优雅关闭。业务定义同名 Bean 即整体接管本配置。</p>
     *
     * <p>两条边界（详见 README「业务侧多线程规约」）：子任务事务与提交线程无关，
     * 需要事务的在子任务上单独标注；{@code Future.get} 必须设超时。</p>
     */
    @Bean(name = "matrixBizExecutor")
    @ConditionalOnProperty(prefix = "matrix-boot.executor.biz", name = "enabled", havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean(name = "matrixBizExecutor")
    public ThreadPoolTaskExecutor matrixBizExecutor(BizExecutorProperties executorProperties) {
        BizExecutorProperties.Biz biz = executorProperties.getBiz();
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(biz.getCoreSize());
        executor.setMaxPoolSize(biz.getMaxSize());
        executor.setQueueCapacity(biz.getQueueCapacity());
        executor.setThreadNamePrefix(biz.getNamePrefix());
        executor.setTaskDecorator(new TraceTaskDecorator());
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(biz.getAwaitTerminationSeconds());
        return executor;
    }

    /** CORS：仅当配置了 allowed-origins 时生效，默认关闭。 */
    @Bean
    public WebMvcConfigurer matrixCorsConfigurer(final WebProperties properties) {
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                WebProperties.Cors cors = properties.getCors();
                if (CollUtils.isEmpty(cors.getAllowedOrigins())) {
                    return;
                }
                registry.addMapping("/**")
                        .allowedOrigins(cors.getAllowedOrigins().toArray(new String[0]))
                        .allowedMethods(methods(cors))
                        .allowedHeaders(cors.getAllowedHeaders().toArray(new String[0]))
                        .maxAge(cors.getMaxAge());
            }
        };
    }

    private String[] methods(WebProperties.Cors cors) {
        return CollUtils.isEmpty(cors.getAllowedMethods())
                ? new String[]{"GET", "POST", "PUT", "DELETE", "OPTIONS"}
                : cors.getAllowedMethods().toArray(new String[0]);
    }
}
