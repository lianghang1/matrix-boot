package com.sfi.matrix.boot.core.config;

import com.sfi.matrix.boot.core.util.SpringContextHolder;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * core 地基自动装配：注册 {@link SpringContextHolder} 静态持有器。
 *
 * <p>EventOps 等静态出口依赖它经容器回填，引入 core 即自动生效，业务侧无需手工注册。
 * 地基不认识任何上层 starter 的配置。</p>
 *
 * @author lianghang
 */
@AutoConfiguration
public class CommonAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public SpringContextHolder springContextHolder() {
        return new SpringContextHolder();
    }
}
