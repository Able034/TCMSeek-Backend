package com.tcmseek.webmanage.excel;

import com.tcmseek.common.core.domain.entity.SysUser;
import com.tcmseek.common.core.domain.model.LoginUser;
import com.tcmseek.common.exception.ServiceException;
import com.tcmseek.framework.web.service.PermissionService;
import com.tcmseek.webmanage.controller.WebExcelImportController;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableGlobalMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ExcelImportBoundaryTest {
    @Configuration
    @EnableTransactionManagement
    @EnableGlobalMethodSecurity(prePostEnabled = true)
    static class Config { }

    @Test
    void modulePermissionAndRollbackApplyAcrossAllBatches() throws Exception {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            ExcelBatchRepository repository = mock(ExcelBatchRepository.class);
            PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
            SimpleTransactionStatus status = new SimpleTransactionStatus();
            when(tx.getTransaction(any())).thenReturn(status);
            context.register(Config.class, WebExcelImportController.class, PermissionService.class);
            context.registerBean(PlatformTransactionManager.class, () -> tx);
            context.registerBean("webExcelImportService", WebExcelImportService.class,
                    () -> new WebExcelImportService(repository, null, null, null));
            context.refresh();
            WebExcelImportController controller = context.getBean(WebExcelImportController.class);
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
            LoginUser user = new LoginUser(new SysUser(), Collections.singleton("webmanage:targetswebmanage:import"));
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(user, null, Collections.emptyList()));
            String[][] values = new String[502][];
            values[0] = new String[] {"tcm_tar_id"};
            for (int i = 1; i < values.length; i++) {
                values[i] = new String[] {"T" + i};
            }
            MultipartFile file = WebExcelImportTest.workbook(new XSSFWorkbook(), values);
            assertThrows(AccessDeniedException.class, () -> controller.excelinput("herbswebmanage", file));
            assertThrows(AccessDeniedException.class, () -> controller.importTemplate("herbswebmanage", new MockHttpServletResponse()));
            verifyNoInteractions(repository);
            doNothing().doThrow(new DuplicateKeyException("second batch"))
                    .when(repository).insert(eq(ImportModule.TARGET), anyList());
            assertThrows(ServiceException.class, () -> controller.excelinput("targetswebmanage", file));
            verify(repository, times(2)).insert(eq(ImportModule.TARGET), anyList());
            verify(tx).rollback(status);
            verify(tx, never()).commit(any());
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
        }
    }
}
