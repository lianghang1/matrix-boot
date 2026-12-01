package com.sfi.matrix.boot.data.datascope;

import com.sfi.matrix.boot.core.datascope.DataScopeType;
import com.sfi.matrix.boot.core.identity.LoginContext;
import com.sfi.matrix.boot.core.identity.LoginUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 数据权限集成测试：SELF 过滤按 create_by 生效、白名单外实体不受影响、
 * 无登录态与无事务均 fail-closed。
 *
 * @author lianghang
 */
@SpringBootTest(classes = DataScopeTest.TestApp.class,
        properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class DataScopeTest {

    private static final long ALICE = 1L;
    private static final long BOB = 2L;

    @Autowired
    ScopedRepository scopedRepository;

    @Autowired
    UnfilteredRepository unfilteredRepository;

    @Autowired
    ScopedService scopedService;

    @AfterEach
    void clearIdentity() {
        LoginContext.clear();
    }

    @BeforeEach
    void cleanUp() {
        scopedRepository.deleteAll();
        unfilteredRepository.deleteAll();
    }

    @Test
    @Transactional
    void selfScopeShouldFilterByCreator() {
        seed(ALICE);
        seed(BOB);

        login(ALICE);
        List<ScopedRecord> visible = scopedService.listSelf();
        assertThat(visible).hasSize(1)
                .allSatisfy(r -> assertThat(r.getCreateBy()).isEqualTo(String.valueOf(ALICE)));

        login(BOB);
        assertThat(scopedService.listSelf()).hasSize(1)
                .allSatisfy(r -> assertThat(r.getCreateBy()).isEqualTo(String.valueOf(BOB)));
    }

    @Test
    @Transactional
    void allScopeShouldSeeEverything() {
        seed(ALICE);
        seed(BOB);

        login(ALICE);
        assertThat(scopedService.listAll()).hasSize(2);
    }

    @Test
    @Transactional
    void entitiesWithoutFilterAnnotationShouldStayVisible() {
        seed(ALICE);
        seed(BOB);
        login(ALICE);
        unfilteredRepository.save(new UnfilteredRecord("公开数据-1"));
        unfilteredRepository.save(new UnfilteredRecord("公开数据-2"));
        unfilteredRepository.flush();

        assertThat(scopedService.listSelf()).hasSize(1)
                .allSatisfy(r -> assertThat(r.getCreateBy()).isEqualTo(String.valueOf(ALICE)));
        assertThat(scopedService.listUnfiltered()).hasSize(2);
    }

    @Test
    void selfScopeWithoutLoginShouldFailClosed() {
        assertThatThrownBy(() -> scopedService.listSelfInTx())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("登录态");
    }

    @Test
    void selfScopeWithoutOuterTransactionShouldAutoStartTx() {
        seed(ALICE);
        seed(BOB);
        login(ALICE);
        List<ScopedRecord> visible = scopedService.listSelfWithoutTx();
        assertThat(visible).hasSize(1)
                .allSatisfy(r -> assertThat(r.getCreateBy()).isEqualTo(String.valueOf(ALICE)));
    }

    private void seed(long creator) {
        login(creator);
        scopedRepository.save(new ScopedRecord("数据-of-" + creator));
        scopedRepository.flush();
    }

    private void login(long accountId) {
        LoginUser user = new LoginUser();
        user.setAccountId(accountId);
        LoginContext.set(user);
    }

    @SpringBootApplication
    static class TestApp {

        @Bean
        ScopedService scopedService() {
            return new ScopedService();
        }
    }

    @Service
    static class ScopedService {

        @Autowired
        ScopedRepository scopedRepository;

        @Autowired
        UnfilteredRepository unfilteredRepository;

        @DataScope(DataScopeType.SELF)
        @Transactional
        public List<ScopedRecord> listSelf() {
            return scopedRepository.findAll();
        }

        @DataScope(DataScopeType.ALL)
        @Transactional
        public List<ScopedRecord> listAll() {
            return scopedRepository.findAll();
        }

        @DataScope(DataScopeType.SELF)
        public List<ScopedRecord> listSelfWithoutTx() {
            return scopedRepository.findAll();
        }

        @Transactional
        public List<UnfilteredRecord> listUnfiltered() {
            return unfilteredRepository.findAll();
        }

        @DataScope(DataScopeType.SELF)
        @Transactional
        public List<ScopedRecord> listSelfInTx() {
            return scopedRepository.findAll();
        }
    }
}
