package com.tcmseek.common.utils.poi;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.context.AnalysisContext;
import com.alibaba.excel.event.AnalysisEventListener;
import com.tcmseek.common.annotation.Excel;
import com.tcmseek.common.exception.ServiceException;
import com.tcmseek.common.utils.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.DirectFieldAccessor;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 按若依 @Excel 表头绑定首个工作表；允许换列序和省略非必填列。 */
final class ExcelRowReader<T> extends AnalysisEventListener<Map<Integer, String>> {
    private final Class<T> type;
    private final List<String> required;
    private final Map<Integer, Field> columns = new HashMap<>();
    private final List<T> rows = new ArrayList<>();

    ExcelRowReader(Class<T> type, List<String> required) {
        this.type = type;
        this.required = required;
    }

    List<T> read(InputStream input) {
        EasyExcel.read(input, this).headRowNumber(1).sheet().doRead();
        return rows;
    }

    @Override
    public void invokeHeadMap(Map<Integer, String> headers, AnalysisContext context) {
        Map<String, Field> fields = new HashMap<>();
        for (Field field : type.getDeclaredFields()) {
            Excel excel = field.getAnnotation(Excel.class);
            String name = field.getName();
            if (excel == null || excel.type() == Excel.Type.EXPORT || "id".equals(name)
                    || "createdAt".equals(name) || "updatedAt".equals(name)) {
                continue;
            }
            fields.put(excel.name(), field);
            fields.put(name, field);
            fields.put(StringUtils.toUnderScoreCase(name), field);
        }
        headers.forEach((index, title) -> {
            Field field = title == null ? null : fields.get(title.trim());
            if (field != null) {
                if (columns.containsValue(field)) {
                    throw new ServiceException("Excel 表头重复：" + field.getAnnotation(Excel.class).name());
                }
                columns.put(index, field);
            }
        });
        for (String name : required) {
            Field field = fields.get(name);
            if (field == null || !columns.containsValue(field)) {
                throw new ServiceException("Excel 缺少必填列：" + (field == null ? name : field.getAnnotation(Excel.class).name()));
            }
        }
    }

    @Override
    public void invoke(Map<Integer, String> cells, AnalysisContext context) {
        T row = BeanUtils.instantiateClass(type);
        DirectFieldAccessor accessor = new DirectFieldAccessor(row);
        columns.forEach((index, field) -> {
            String text = cells.get(index);
            if (text == null || text.trim().isEmpty()) {
                return;
            }
            try {
                String value = text.trim();
                if (field.getType() == Long.class) {
                    accessor.setPropertyValue(field.getName(), new BigDecimal(value).longValueExact());
                } else if (field.getType() == Double.class) {
                    double number = Double.parseDouble(value);
                    if (!Double.isFinite(number)) {
                        throw new NumberFormatException();
                    }
                    accessor.setPropertyValue(field.getName(), number);
                } else {
                    accessor.setPropertyValue(field.getName(), value);
                }
            } catch (IllegalArgumentException | ArithmeticException ex) {
                throw new ServiceException("Excel 第 " + (context.readRowHolder().getRowIndex() + 1)
                        + " 行「" + field.getAnnotation(Excel.class).name() + "」格式错误");
            }
        });
        rows.add(row);
    }

    @Override
    public void doAfterAllAnalysed(AnalysisContext context) {
        // 统一由导入模板完成跨批次去重与写入。
    }
}
