package com.tcmseek.webmanage.excel;

import com.tcmseek.common.annotation.Excel;
import com.tcmseek.common.exception.ServiceException;
import com.tcmseek.common.utils.poi.ExcelImportTemplate;
import com.tcmseek.common.utils.poi.ExcelImportTemplate.ImportResult;
import com.tcmseek.webmanage.domain.CoreTcmHerbs;
import com.tcmseek.webmanage.domain.HerbCompoundRel;
import com.tcmseek.webmanage.domain.TcmCompounds;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WebExcelImportTest {
    private final ExcelBatchRepository repository = mock(ExcelBatchRepository.class);
    private final WebExcelImportService service = new WebExcelImportService(repository, null, null, null);

    @Test
    void allBusinessTemplatesHaveUnambiguousHeadersAndExcludeSystemColumns() throws Exception {
        Set<String> permissions = new HashSet<>();
        for (ImportModule module : ImportModule.values()) {
            String permission = module.permission();
            assertTrue(permissions.add(permission));
            String path = permission.split(":")[1];
            assertSame(module, ImportModule.resolve(path));
            List<String> fields = ExcelBatchRepository.fields(module);
            assertTrue(fields.containsAll(module.required) && fields.containsAll(module.keys), path);
            MockHttpServletResponse response = new MockHttpServletResponse();
            service.downloadTemplate(path, response);
            try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(response.getContentAsByteArray()))) {
                Row header = wb.getSheetAt(0).getRow(0);
                Set<String> names = new HashSet<>();
                header.forEach(cell -> assertTrue(names.add(cell.getStringCellValue()), path));
                assertEquals(fields.size(), names.size(), path);
                for (String field : fields) {
                    assertTrue(names.contains(module.type.getDeclaredField(field).getAnnotation(Excel.class).name()), field);
                }
            }
        }
        assertEquals(35, permissions.size());
        assertEquals("webmanage:cbbrelwebmanage:excelinput", service.permission("cbbrelwebmanage"));
        assertEquals("webmanage:herbswebmanage:import", service.permission("herbswebmanage"));
        assertThrows(ServiceException.class, () -> service.permission("userweb"));
    }

    @Test
    void headerOrderDoesNotMatterAndClientCannotChooseRowId() throws Exception {
        MultipartFile file = workbook(new XSSFWorkbook(), new String[][] {
                {"id", "中药名称（中文）", "tcm_herb_id", "功效（英文）", "功效（中文）"},
                {"99", "黄芪", " H1 ", "tonic", "补气"}, {"98", "人参", "H2"},
                {"97", "重复", "h1"}, {"96", "", "H3"}
        });
        CoreTcmHerbs previous = new CoreTcmHerbs();
        previous.setId(8L);
        previous.setTcmHerbId("H2");
        when(repository.findExisting(eq(ImportModule.HERB), eq(CoreTcmHerbs.class), anyList()))
                .thenReturn(Collections.singletonList(previous));
        ImportResult result = service.excelinput("herbswebmanage", file);
        assertEquals(4, result.getTotal());
        assertEquals(1, result.getInserted());
        assertEquals(1, result.getUpdated());
        assertEquals(1, result.getMissingRequired());
        assertEquals(1, result.getDuplicatedInExcel());
        verify(repository).insert(eq(ImportModule.HERB), argThat(rows -> {
            CoreTcmHerbs herb = (CoreTcmHerbs) rows.get(0);
            return herb.getId() == null && "H1".equals(herb.getTcmHerbId())
                    && "tonic".equals(herb.getFunctionEn()) && "补气".equals(herb.getEfficacyZh());
        }));
        verify(repository).update(eq(ImportModule.HERB), argThat(rows -> ((CoreTcmHerbs) rows.get(0)).getId() == 8L));
    }

    @Test
    void legacyXlsKeepsDecimalValues() throws Exception {
        MultipartFile file = workbook(new HSSFWorkbook(), new String[][] {
                {"inchikey", "molecular_weight", "logp"}, {"X", "180.157", "-2.7"}
        });
        service.excelinput("compoundswebmanage", file);
        verify(repository).insert(eq(ImportModule.COMPOUND), argThat(rows -> {
            TcmCompounds compound = (TcmCompounds) rows.get(0);
            return compound.getMolecularWeight() == 180.157 && compound.getLogp() == -2.7;
        }));
    }

    @Test
    void rejectsBadColumnsOrInvalidNumbersBeforeWriting() throws Exception {
        for (String[][] data : Arrays.asList(new String[][] {{"unknown"}, {"X"}},
                new String[][] {{"inchikey", "InChIKey唯一标识"}, {"X", "Y"}},
                new String[][] {{"inchikey", "pubchem_cid"}, {"X", "1.2"}})) {
            MultipartFile file = workbook(new XSSFWorkbook(), data);
            assertThrows(ServiceException.class, () -> service.excelinput("compoundswebmanage", file));
        }
        verifyNoInteractions(repository);
    }

    @Test
    void compositeKeyIncludesSourceAndBatchSizesAreBounded() throws Exception {
        String[][] data = new String[805][];
        data[0] = new String[] {"tcmHerbId", "inchikey", "source"};
        for (int i = 1; i <= 801; i++) {
            data[i] = new String[] {"H" + i, "K", "S"};
        }
        data[802] = new String[] {"H1", "K", "S2"};
        data[803] = new String[] {"H1", "K", ""};
        data[804] = new String[] {"H1", "K", ""};
        List<Integer> queries = new ArrayList<>();
        List<Integer> writes = new ArrayList<>();
        ImportResult result = ExcelImportTemplate.importExcelByRows(workbook(new XSSFWorkbook(), data),
                HerbCompoundRel.class, ImportModule.HERB_COMPOUND.required, ImportModule.HERB_COMPOUND.keys,
                rows -> { queries.add(rows.size()); return Collections.emptyList(); },
                rows -> writes.add(rows.size()), rows -> fail("unexpected update"));
        assertEquals(Arrays.asList(800, 3), queries);
        assertEquals(Arrays.asList(500, 303), writes);
        assertEquals(1, result.getDuplicatedInExcel());
    }

    @Test
    void writesOnlyBusinessFieldsAndBindsTheDatabaseIdLast() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ExcelBatchRepository batch = new ExcelBatchRepository(jdbc);
        HerbCompoundRel row = new HerbCompoundRel();
        row.setId(10L);
        row.setAnnotation("text ' | ?");
        batch.update(ImportModule.HERB_COMPOUND, Collections.singletonList(row));
        verify(jdbc).batchUpdate(eq("update `herb_compound_rel` set `annotation` = coalesce(?, `annotation`) where id = ?"),
                org.mockito.ArgumentMatchers.<List<Object[]>>argThat(args ->
                        Arrays.equals(new Object[] {"text ' | ?", 10L}, args.get(0))));
    }

    static MultipartFile workbook(Workbook wb, String[][] values) throws Exception {
        try (Workbook book = wb; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet();
            for (int i = 0; i < values.length; i++) {
                Row row = sheet.createRow(i);
                for (int j = 0; j < values[i].length; j++) {
                    row.createCell(j).setCellValue(values[i][j]);
                }
            }
            book.write(out);
            return new MockMultipartFile("file", wb instanceof HSSFWorkbook ? "data.xls" : "data.xlsx", null, out.toByteArray());
        }
    }
}
