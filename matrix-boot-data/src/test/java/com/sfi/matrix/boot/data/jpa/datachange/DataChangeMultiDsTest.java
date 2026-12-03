package com.sfi.matrix.boot.data.jpa.datachange;

import com.alibaba.ttl.TtlRunnable;
import com.sfi.matrix.boot.data.jpa.datasource.DataSourceContextHolder;
import com.sfi.matrix.boot.data.jpa.datasource.TargetDataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 多数据源 + 数据变更留痕组合测试：补上 {@link DataChangeTest}（单数据源）未覆盖的双库场景。
 *
 * <p>验证三件事：
 * <ol>
 *   <li>从库提交后 POST_COMMIT 照常发布事件（事务管理器仍是单 JpaTransactionManager，路由不影响提交语义）；</li>
 *   <li>从库回滚不发事件（onPost*CommitFailed 仍生效）；</li>
 *   <li>异步消费线程是否继承了业务方法的数据源 key——用 {@link TtlRunnable} 精确复刻
 *       {@code TraceTaskDecorator} 的行为，探测留痕落库 Sink 实施时必须显式覆盖数据源的隐患。</li>
 * </ol>
 *
 * @author lianghang
 */
@SpringBootTest(classes = DataChangeMultiDsTest.TestApp.class, properties = {
        "matrix-boot.datasource.dynamic.enabled=true",
        "matrix-boot.datasource.dynamic.primary=master",
        "matrix-boot.datasource.dynamic.datasources.master.url=" + DataChangeMultiDsTest.MASTER_URL,
        "matrix-boot.datasource.dynamic.datasources.master.driver-class-name=org.h2.Driver",
        "matrix-boot.datasource.dynamic.datasources.slave.url=" + DataChangeMultiDsTest.SLAVE_URL,
        "matrix-boot.datasource.dynamic.datasources.slave.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class DataChangeMultiDsTest {

    static final String MASTER_URL = "jdbc:h2:mem:dc_multi_master;DB_CLOSE_DELAY=-1";
    static final String SLAVE_URL = "jdbc:h2:mem:dc_multi_slave;DB_CLOSE_DELAY=-1";

    @Autowired
    TrackedRepository repository;
    @Autowired
    MultiDsService service;
    @Autowired
    EventCollector collector;
    @Autowired
    AsyncProbe probe;

    /** slave 是独立 H2 内存库，schema 对 Hibernate 不可见，手工建表（列对齐 BaseEntity + TrackedRecord）。 */
    @BeforeAll
    static void createSlaveTable() {
        new JdbcTemplate(raw(SLAVE_URL)).execute("CREATE TABLE IF NOT EXISTS tracked_record ("
                + "id BIGINT PRIMARY KEY, name VARCHAR(64), age INT, "
                + "create_time TIMESTAMP NOT NULL, update_time TIMESTAMP, "
                + "create_by VARCHAR(64), update_by VARCHAR(64))");
    }

    @BeforeEach
    void clean() {
        new JdbcTemplate(raw(MASTER_URL)).update("DELETE FROM tracked_record");
        new JdbcTemplate(raw(SLAVE_URL)).update("DELETE FROM tracked_record");
        collector.clear();
        probe.clear();
    }

    @Test
    void commitOnSlaveShouldPublishAfterCommit() {
        service.saveOnSlave(new TrackedRecord("从库提交", 30));

        assertThat(masterCount()).isEqualTo(0);
        assertThat(slaveCount()).isEqualTo(1);
        assertThat(collector.events()).hasSize(1);
        DataChangedEvent event = collector.events().get(0);
        assertThat(event.getOperateType()).isEqualTo(DataChangedEvent.OperateType.INSERT);
        assertThat(event.getTableName()).isEqualTo("tracked_record");
        assertThat(event.getChanges()).extracting(DataChangedEvent.FieldChange::getField)
                .contains("name", "age");
    }

    @Test
    void rollbackOnSlaveShouldNotPublish() {
        try {
            service.saveThenFailOnSlave(new TrackedRecord("从库回滚", 1));
        } catch (IllegalStateException expected) {
            // 业务异常驱动从库事务回滚
        }
        assertThat(masterCount()).isEqualTo(0);
        assertThat(slaveCount()).isEqualTo(0);
        assertThat(collector.events()).isEmpty();
    }

    @Test
    void publishAndAsyncConsumerShouldInheritSlaveKey() throws Exception {
        service.saveOnSlave(new TrackedRecord("上下文探测", 2));
        probe.awaitAsyncDone();

        assertThat(collector.events()).hasSize(1);
        assertThat(probe.publishKeys).containsExactly("slave");
        // 当前机制：TTL 把 POST_COMMIT 发布时刻的数据源 key 透传到异步线程。
        // 这是留痕落库 Sink 实施时必须处理的事实——消费者须显式 @TargetDataSource("primary")
        // （或先清 DataSourceContextHolder），否则痕迹会被写到业务从库。
        assertThat(probe.asyncKeys).containsExactly("slave");
    }

    private static DataSource raw(String url) {
        return DataSourceBuilder.create().url(url).driverClassName("org.h2.Driver").build();
    }

    private int masterCount() {
        return count(MASTER_URL);
    }

    private int slaveCount() {
        return count(SLAVE_URL);
    }

    private int count(String url) {
        return new JdbcTemplate(raw(url))
                .queryForObject("SELECT COUNT(*) FROM tracked_record", Integer.class);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.sfi.matrix.boot.data.jpa")
    @EnableJpaRepositories(basePackages = "com.sfi.matrix.boot.data.jpa")
    static class TestApp {

        @Bean
        MultiDsService multiDsService() {
            return new MultiDsService();
        }

        @Bean
        AsyncProbe asyncProbe() {
            return new AsyncProbe();
        }

        @Bean
        EventCollector eventCollector() {
            return new EventCollector();
        }
    }

    /** 显式从库写入：数据源切面（HIGHEST_PRECEDENCE）先压栈，事务内 commit 时栈未弹。 */
    @Component
    static class MultiDsService {

        @Autowired
        TrackedRepository repository;

        @TargetDataSource("slave")
        @Transactional("transactionManager")
        public void saveOnSlave(TrackedRecord record) {
            repository.save(record);
        }

        @TargetDataSource("slave")
        @Transactional("transactionManager")
        public void saveThenFailOnSlave(TrackedRecord record) {
            repository.save(record);
            throw new IllegalStateException("故意失败，驱动从库回滚");
        }
    }

    /** 同步捕获发布时刻的数据源 key，并用 TtlRunnable 复刻 TraceTaskDecorator 的异步透传。 */
    @Component
    static class AsyncProbe {

        final List<String> publishKeys = new CopyOnWriteArrayList<>();
        final List<String> asyncKeys = new CopyOnWriteArrayList<>();
        final ExecutorService pool = Executors.newSingleThreadExecutor();

        @EventListener
        public void onEvent(DataChangedEvent event) {
            publishKeys.add(DataSourceContextHolder.peek());
            pool.submit(TtlRunnable.get(() -> asyncKeys.add(DataSourceContextHolder.peek())));
        }

        void clear() {
            publishKeys.clear();
            asyncKeys.clear();
        }

        /** 单线程池 FIFO：等标记任务执行完，此前提交的 asyncKeys.add 必然已完成。 */
        void awaitAsyncDone() throws InterruptedException {
            CountDownLatch latch = new CountDownLatch(1);
            pool.submit(TtlRunnable.get(latch::countDown));
            latch.await(5, TimeUnit.SECONDS);
        }
    }
}
