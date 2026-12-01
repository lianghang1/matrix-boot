package com.sfi.matrix.boot.data.query;

import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * 测试应用：只开自动配置（含 DataSource / JdbcTemplate / Bean Searcher / matrix-query），
 * 不做组件扫描。
 */
@Configuration
@EnableAutoConfiguration
public class TestApp {
}
