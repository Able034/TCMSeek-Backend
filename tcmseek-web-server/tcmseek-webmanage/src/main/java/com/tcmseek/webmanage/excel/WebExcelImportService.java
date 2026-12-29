package com.tcmseek.webmanage.excel;

import com.tcmseek.common.utils.poi.ExcelImportTemplate;
import com.tcmseek.common.utils.poi.ExcelImportTemplate.ImportResult;
import com.tcmseek.common.utils.poi.ExcelUtil;
import com.tcmseek.webmanage.service.ICompoundAdmetService;
import com.tcmseek.webmanage.service.ICompoundTargetRelService;
import com.tcmseek.webmanage.service.ICompoundTranscriptomicsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletResponse;

@Service
public class WebExcelImportService {
    private final ExcelBatchRepository repository;
    private final ICompoundAdmetService admet;
    private final ICompoundTargetRelService compoundTarget;
    private final ICompoundTranscriptomicsService transcriptomics;

    public WebExcelImportService(ExcelBatchRepository repository, ICompoundAdmetService admet,
                                 ICompoundTargetRelService compoundTarget, ICompoundTranscriptomicsService transcriptomics) {
        this.repository = repository;
        this.admet = admet;
        this.compoundTarget = compoundTarget;
        this.transcriptomics = transcriptomics;
    }

    public String permission(String path) {
        return ImportModule.resolve(path).permission();
    }

    public void downloadTemplate(String path, HttpServletResponse response) {
        ImportModule module = ImportModule.resolve(path);
        ExcelUtil<?> excel = new ExcelUtil<>(module.type);
        excel.hideColumn("id", "createdAt", "updatedAt");
        response.setHeader("Content-Disposition", "attachment; filename=" + module.table + ".xlsx");
        excel.importTemplateExcel(response, module.table);
    }

    @Transactional(rollbackFor = Exception.class)
    public ImportResult excelinput(String path, MultipartFile file) {
        ImportModule module = ImportModule.resolve(path);
        // 已有独立 Mapper 的模块继续复用各自的 Service 和批量 SQL。
        switch (module) {
            case ADMET: return admet.excelinput(file);
            case COMPOUND_TARGET: return compoundTarget.excelinput(file);
            case COMPOUND_RNA: return transcriptomics.excelinput(file);
            default: return importRows(file, module, module.type);
        }
    }

    private <T> ImportResult importRows(MultipartFile file, ImportModule module, Class<T> type) {
        return ExcelImportTemplate.importExcelByRows(file, type, module.required, module.keys,
                rows -> repository.findExisting(module, type, rows),
                rows -> repository.insert(module, rows),
                rows -> repository.update(module, rows));
    }
}
