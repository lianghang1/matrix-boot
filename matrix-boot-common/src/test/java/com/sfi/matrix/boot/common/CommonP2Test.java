package com.sfi.matrix.boot.common;

import com.sfi.matrix.boot.common.exception.BizException;
import com.sfi.matrix.boot.common.exception.GlobalErrorCode;
import com.sfi.matrix.boot.common.request.PageParam;
import com.sfi.matrix.boot.common.util.JsonUtils;
import com.sfi.matrix.boot.common.validation.ValidationUtils;
import org.junit.jupiter.api.Test;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommonP2Test {

    // ---------- JsonUtils Long→String ----------

    static class WithId {
        public Long id = 1234567890123456789L;
        public Integer count = 3;
    }

    @Test
    void longSerializedAsString() {
        String json = JsonUtils.toJson(new WithId());
        assertTrue(json.contains("\"id\":\"1234567890123456789\""));
        assertTrue(json.contains("\"count\":3"));
        WithId back = JsonUtils.fromJson("{\"id\":\"1234567890123456789\",\"count\":\"3\"}", WithId.class);
        assertEquals(1234567890123456789L, back.id);
        assertEquals(3, back.count.intValue());
    }

    // ---------- PageParam ----------

    @Test
    void pageParamSemantics() {
        PageParam param = new PageParam();
        assertTrue(param.isPaged());
        param.setPageSize(PageParam.PAGE_SIZE_NONE);
        assertTrue(param.isUnpaged());
    }

    // ---------- ValidationUtils（纯 Bean Validation 封装，零 Spring 依赖，留 common）----------

    static class Form {
        @NotNull(message = "名称不能为空")
        private String name = null;

        @Min(value = 1, message = "数量至少为 1")
        @Max(value = 10, message = "数量最多为 10")
        private Integer count = 99;

        String getName() {
            return name;
        }

        Integer getCount() {
            return count;
        }
    }

    @Test
    void programmaticValidationThrowsBizException() {
        BizException e = assertThrows(BizException.class, () -> ValidationUtils.validate(new Form()));
        assertTrue(e.getMessage().contains("数量") || e.getMessage().contains("名称"));
        assertTrue(e.getErrorCode() == GlobalErrorCode.BAD_REQUEST);
    }

    @Test
    void validObjectPassesSilently() {
        Form form = new Form();
        form.name = "x";
        form.count = 5;
        ValidationUtils.validate(form);
    }
}
