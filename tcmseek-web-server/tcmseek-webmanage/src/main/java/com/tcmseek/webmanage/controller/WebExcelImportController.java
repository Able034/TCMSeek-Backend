package com.tcmseek.webmanage.controller;

import com.tcmseek.common.annotation.Log;
import com.tcmseek.common.core.domain.AjaxResult;
import com.tcmseek.common.enums.BusinessType;
import com.tcmseek.common.exception.ServiceException;
import com.tcmseek.common.utils.poi.ExcelImportTemplate.ImportResult;
import com.tcmseek.webmanage.excel.WebExcelImportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletResponse;

@RestController
@RequestMapping("/webmanage/{module}")
public class WebExcelImportController {
    private static final Logger log = LoggerFactory.getLogger(WebExcelImportController.class);
    private final WebExcelImportService service;

    public WebExcelImportController(WebExcelImportService service) {
        this.service = service;
    }

    @PreAuthorize("@ss.hasPermi(@webExcelImportService.permission(#p0))")
    @PostMapping("/importTemplate")
    public void importTemplate(@PathVariable("module") String module, HttpServletResponse response) {
        service.downloadTemplate(module, response);
    }

    @PreAuthorize("@ss.hasPermi(@webExcelImportService.permission(#p0))")
    @Log(title = "业务数据 Excel 导入", businessType = BusinessType.IMPORT)
    @PostMapping("/excelinput")
    public AjaxResult excelinput(@PathVariable("module") String module, @RequestParam("file") MultipartFile file) {
        try {
            ImportResult result = service.excelinput(module, file);
            String summary = String.format("共 %d 行，新增 %d 行，匹配已有 %d 行，跳过重复 %d 行、缺少必填值 %d 行",
                    result.getTotal(), result.getInserted(), result.getUpdated(), result.getDuplicatedInExcel(),
                    result.getMissingRequired());
            return AjaxResult.success(summary, result);
        } catch (DataAccessException ex) {
            log.error("Excel 导入写库失败，模块：{}", module, ex);
            throw new ServiceException("导入失败，本次写入已回滚，请检查字段长度、数据类型及唯一键约束");
        }
    }
}
