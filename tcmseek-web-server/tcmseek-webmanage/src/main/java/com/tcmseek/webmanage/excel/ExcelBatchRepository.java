package com.tcmseek.webmanage.excel;

import com.tcmseek.common.annotation.Excel;
import com.tcmseek.common.utils.StringUtils;
import org.springframework.beans.DirectFieldAccessor;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** 仅导入白名单实体声明的 Excel 业务列，所有单元格值均通过 JDBC 参数绑定。 */
@Repository
class ExcelBatchRepository {
    private final JdbcTemplate jdbc;

    ExcelBatchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    static List<String> fields(ImportModule module) {
        return Arrays.stream(module.type.getDeclaredFields())
                .filter(f -> f.isAnnotationPresent(Excel.class) && f.getAnnotation(Excel.class).type() != Excel.Type.EXPORT)
                .map(Field::getName)
                .filter(f -> !"id".equals(f) && !"createdAt".equals(f) && !"updatedAt".equals(f))
                .collect(Collectors.toList());
    }

    private static String column(String field) {
        return "`" + StringUtils.toUnderScoreCase(field) + "`";
    }

    private static String columns(List<String> fields) {
        return fields.stream().map(ExcelBatchRepository::column).collect(Collectors.joining(", "));
    }

    private static String placeholders(int size) {
        return String.join(", ", Collections.nCopies(size, "?"));
    }

    <T> List<T> findExisting(ImportModule module, Class<T> type, List<T> rows) {
        List<Object> args = new ArrayList<>();
        for (T row : rows) {
            DirectFieldAccessor accessor = new DirectFieldAccessor(row);
            for (String key : module.keys) {
                args.add(accessor.getPropertyValue(key));
            }
        }
        String condition;
        if (module.keys.size() == 1) {
            condition = columns(module.keys) + " in (" + placeholders(rows.size()) + ")";
        } else {
            // 可空来源/关系的空串与 NULL 代表同一个未标注来源，必填键保持可用索引。
            String match = module.keys.stream().map(key -> module.required.contains(key)
                    ? column(key) + " = ?" : "coalesce(" + column(key) + ", '') = coalesce(?, '')")
                    .collect(Collectors.joining(" and ", "(", ")"));
            condition = String.join(" or ", Collections.nCopies(rows.size(), match));
        }
        String sql = "select id, created_at, " + columns(module.keys) + " from `" + module.table
                + "` where " + condition + " for update";
        return jdbc.query(sql, BeanPropertyRowMapper.newInstance(type), args.toArray());
    }

    void insert(ImportModule module, List<?> rows) {
        List<String> fields = fields(module);
        String sql = "insert into `" + module.table + "` (" + columns(fields) + ") values (" + placeholders(fields.size()) + ")";
        write(sql, fields, rows);
    }

    void update(ImportModule module, List<?> rows) {
        List<String> fields = fields(module);
        fields.removeAll(module.keys);
        if (fields.isEmpty()) {
            return; // 纯关系行已存在，不产生无效写入。
        }
        String assignments = fields.stream().map(ExcelBatchRepository::column)
                .map(col -> col + " = coalesce(?, " + col + ")").collect(Collectors.joining(", "));
        fields.add("id");
        write("update `" + module.table + "` set " + assignments + " where id = ?", fields, rows);
    }

    private void write(String sql, List<String> fields, List<?> rows) {
        List<Object[]> args = new ArrayList<>();
        for (Object row : rows) {
            DirectFieldAccessor accessor = new DirectFieldAccessor(row);
            args.add(fields.stream().map(accessor::getPropertyValue).toArray());
        }
        jdbc.batchUpdate(sql, args);
    }
}
