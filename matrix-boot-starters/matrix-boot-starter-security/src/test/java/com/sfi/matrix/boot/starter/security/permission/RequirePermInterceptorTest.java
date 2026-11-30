package com.sfi.matrix.boot.starter.security.permission;

import com.sfi.matrix.boot.common.exception.BizException;
import com.sfi.matrix.boot.starter.security.anonymous.Anonymous;
import com.sfi.matrix.boot.starter.security.identity.AccountType;
import com.sfi.matrix.boot.starter.security.identity.LoginContext;
import com.sfi.matrix.boot.starter.security.identity.LoginUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * @RequirePerm 拦截器测试：直接构造 HandlerMethod 调 preHandle，
 * 验证 ANY/ALL/类级（含继承方法）/匿名豁免/未标注放行。
 *
 * @author lianghang
 */
class RequirePermInterceptorTest {

    private final PermissionChecker checker = new PermissionChecker();
    private final RequirePermInterceptor interceptor = new RequirePermInterceptor(checker);
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @AfterEach
    void tearDown() {
        LoginContext.clear();
    }

    /** 用目标对象与其类型构造 HandlerMethod，模拟 MVC 分发到该类的方法。 */
    private HandlerMethod handler(Object bean, String methodName) throws Exception {
        Method m = bean.getClass().getMethod(methodName);
        return new HandlerMethod(bean, m);
    }

    private void handle(HandlerMethod hm) {
        interceptor.preHandle(request, response, hm);
    }

    @Test
    void anyOfPassesWithOnePermission() throws Exception {
        login("system:user:list");
        assertThatCode(() -> handle(handler(new DemoService(), "anyOf"))).doesNotThrowAnyException();
    }

    @Test
    void anyOfFailsWithoutAnyPermission() throws Exception {
        login("system:other:view");
        HandlerMethod hm = handler(new DemoService(), "anyOf");
        BizException e = catchThrowableOfType(() -> handle(hm), BizException.class);
        assertThat(e.getErrorCode().getCode()).isEqualTo(1003);
        assertThat(e).hasMessageContaining("system:user:list");
    }

    @Test
    void allOfRequiresEveryPermission() throws Exception {
        HandlerMethod hm = handler(new DemoService(), "allOf");
        login("system:user:list");
        BizException e = catchThrowableOfType(() -> handle(hm), BizException.class);
        assertThat(e.getErrorCode().getCode()).isEqualTo(1003);

        login("system:user:list", "system:user:export");
        assertThatCode(() -> handle(hm)).doesNotThrowAnyException();
    }

    @Test
    void classLevelAnnotationAppliesToUnannotatedMethod() throws Exception {
        HandlerMethod hm = handler(new ClassLevelService(), "ordinary");
        login("system:role:list");
        assertThatCode(() -> handle(hm)).doesNotThrowAnyException();

        LoginContext.clear();
        BizException e = catchThrowableOfType(() -> handle(hm), BizException.class);
        assertThat(e.getErrorCode().getCode()).isEqualTo(1001);
    }

    @Test
    void classLevelAnnotationInterceptsInheritedMethod() throws Exception {
        // CRUD 基类场景：注解在子类，调用的方法继承自父类，仍应拦截
        HandlerMethod hm = handler(new InheritedService(), "inheritedMethod");
        login("system:dept:list");
        assertThatCode(() -> handle(hm)).doesNotThrowAnyException();

        LoginContext.clear();
        BizException e = catchThrowableOfType(() -> handle(hm), BizException.class);
        assertThat(e.getErrorCode().getCode()).isEqualTo(1001);
    }

    @Test
    void anonymousMethodBypassesPermissionCheck() throws Exception {
        // 未登录，@Anonymous 方法应放行
        assertThatCode(() -> handle(handler(new DemoService(), "anonymousApi"))).doesNotThrowAnyException();
    }

    @Test
    void unannotatedMethodPassesThrough() throws Exception {
        // 未登录且无注解：拦截器不干预（认证边界由 SecurityFilterChain 负责）
        assertThatCode(() -> handle(handler(new DemoService(), "publicApi"))).doesNotThrowAnyException();
    }

    @Test
    void crudSlotPicksCodeBySlotNotMethodName() throws Exception {
        // 槽位显式映射：save 方法取 @CrudPerm.save()，list 取 list()，与拼方法名无关
        HandlerMethod save = handler(new CrudController(), "save");
        login("system:user:save");
        assertThatCode(() -> handle(save)).doesNotThrowAnyException();

        LoginContext.clear();
        login("system:user:list");
        BizException e = catchThrowableOfType(() -> handle(save), BizException.class);
        assertThat(e.getErrorCode().getCode()).isEqualTo(1003);
        assertThat(e).hasMessageContaining("system:user:save");
    }

    @Test
    void crudSlotReadWriteSeparation() throws Exception {
        // list 用 list 码，save 用 save 码，两者互不串
        login("system:user:list");
        assertThatCode(() -> handle(handler(new CrudController(), "list"))).doesNotThrowAnyException();
        BizException e = catchThrowableOfType(
                () -> handle(handler(new CrudController(), "save")), BizException.class);
        assertThat(e).isNotNull();
    }

    @Test
    void crudSlotWorksOnInheritedMethod() throws Exception {
        // 槽位标在基类方法上，子类不重写也生效
        login("system:user:delete");
        assertThatCode(() -> handle(handler(new CrudController(), "delete"))).doesNotThrowAnyException();

        LoginContext.clear();
        BizException e = catchThrowableOfType(
                () -> handle(handler(new CrudController(), "delete")), BizException.class);
        assertThat(e.getErrorCode().getCode()).isEqualTo(1001);
    }

    @Test
    void crudSlotStillWorksWhenSubclassOverrides() throws Exception {
        // 子类重写 save（不重复标槽位），沿继承链仍能找到基类的 @CrudPermSlot
        login("system:user:save");
        assertThatCode(() -> handle(handler(new OverrideCrudController(), "save"))).doesNotThrowAnyException();

        LoginContext.clear();
        BizException e = catchThrowableOfType(
                () -> handle(handler(new OverrideCrudController(), "save")), BizException.class);
        assertThat(e).isNotNull();
    }

    @Test
    void methodLevelRequirePermOverridesCrudSlot() throws Exception {
        // 自定义端点用方法级 @RequirePerm，优先于类级 @CrudPerm 的槽位
        login("system:user:export");
        assertThatCode(() -> handle(handler(new CrudController(), "export"))).doesNotThrowAnyException();
    }

    private void login(String... permissions) {
        LoginUser user = new LoginUser();
        user.setAccountId(1L);
        user.setAccountNo("admin");
        user.setAccountType(AccountType.OPERATOR);
        user.setDisplayName("管理员");
        user.setPermissions(new HashSet<>(Arrays.asList(permissions)));
        LoginContext.set(user);
    }

    public static class DemoService {
        @RequirePerm("system:user:list")
        public String anyOf() { return "ok"; }

        @RequirePerm(value = {"system:user:list", "system:user:export"}, mode = RequirePerm.Mode.ALL)
        public String allOf() { return "ok"; }

        @Anonymous
        @RequirePerm("system:user:list")
        public String anonymousApi() { return "ok"; }

        public String publicApi() { return "ok"; }
    }

    @RequirePerm("system:role:list")
    public static class ClassLevelService {
        public String ordinary() { return "ok"; }
    }

    public static class BaseService {
        public String inheritedMethod() { return "ok"; }
    }

    @RequirePerm("system:dept:list")
    public static class InheritedService extends BaseService {
    }

    /** 模拟 CRUD 基类：槽位标在方法上，权限码在子类类级声明。 */
    public static abstract class AbstractCrudController {
        @CrudPermSlot(CrudSlot.LIST)
        public String list() { return "ok"; }

        @CrudPermSlot(CrudSlot.GET)
        public String get() { return "ok"; }

        @CrudPermSlot(CrudSlot.SAVE)
        public String save() { return "ok"; }

        @CrudPermSlot(CrudSlot.DELETE)
        public String delete() { return "ok"; }

        public String export() { return "ok"; }
    }

    @CrudPerm(
            list = "system:user:list",
            get = "system:user:list",
            save = "system:user:save",
            delete = "system:user:delete")
    public static class CrudController extends AbstractCrudController {
        @RequirePerm("system:user:export")
        @Override
        public String export() { return "ok"; }
    }

    /** 子类重写 save 且不重复标槽位，验证沿继承链查找 @CrudPermSlot 仍生效。 */
    @CrudPerm(
            list = "system:user:list",
            get = "system:user:list",
            save = "system:user:save",
            delete = "system:user:delete")
    public static class OverrideCrudController extends AbstractCrudController {
        @Override
        public String save() { return "ok"; }
    }
}
