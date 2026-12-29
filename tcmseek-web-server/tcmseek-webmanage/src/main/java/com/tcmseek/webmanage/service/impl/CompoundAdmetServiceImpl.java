package com.tcmseek.webmanage.service.impl;

import com.tcmseek.common.utils.poi.ExcelImportTemplate;
import com.tcmseek.webmanage.domain.CompoundAdmet;
import com.tcmseek.webmanage.mapper.CompoundAdmetMapper;
import com.tcmseek.webmanage.service.ICompoundAdmetService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.List;

/**
 * 化合物ADMET预测结果Service业务层处理
 *
 * @author Able
 * @date 2025-11-13
 */
@Service
public class CompoundAdmetServiceImpl implements ICompoundAdmetService
{

    @Autowired
    private CompoundAdmetMapper compoundAdmetMapper;

    /**
     * 查询化合物ADMET预测结果
     *
     * @param id 化合物ADMET预测结果主键
     * @return 化合物ADMET预测结果
     */
    @Override
    public CompoundAdmet selectCompoundAdmetById(Long id)
    {
        return compoundAdmetMapper.selectCompoundAdmetById(id);
    }

    /**
     * 查询化合物ADMET预测结果列表
     *
     * @param compoundAdmet 化合物ADMET预测结果
     * @return 化合物ADMET预测结果
     */
    @Override
    public List<CompoundAdmet> selectCompoundAdmetList(CompoundAdmet compoundAdmet)
    {
        return compoundAdmetMapper.selectCompoundAdmetList(compoundAdmet);
    }

    /**
     * 新增化合物ADMET预测结果
     *
     * @param compoundAdmet 化合物ADMET预测结果
     * @return 结果
     */
    @Override
    public int insertCompoundAdmet(CompoundAdmet compoundAdmet)
    {
        return compoundAdmetMapper.insertCompoundAdmet(compoundAdmet);
    }

    /**
     * 修改化合物ADMET预测结果
     *
     * @param compoundAdmet 化合物ADMET预测结果
     * @return 结果
     */
    @Override
    public int updateCompoundAdmet(CompoundAdmet compoundAdmet)
    {
        return compoundAdmetMapper.updateCompoundAdmet(compoundAdmet);
    }

    /**
     * 批量删除化合物ADMET预测结果
     *
     * @param ids 需要删除的化合物ADMET预测结果主键
     * @return 结果
     */
    @Override
    public int deleteCompoundAdmetByIds(Long[] ids)
    {
        return compoundAdmetMapper.deleteCompoundAdmetByIds(ids);
    }

    /**
     * 删除化合物ADMET预测结果信息
     *
     * @param id 化合物ADMET预测结果主键
     * @return 结果
     */
    @Override
    public int deleteCompoundAdmetById(Long id)
    {
        return compoundAdmetMapper.deleteCompoundAdmetById(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ExcelImportTemplate.ImportResult excelinput(MultipartFile file) {
        return ExcelImportTemplate.importExcel(file, CompoundAdmet.class,
                Arrays.asList("inchikey"), Arrays.asList("inchikey"),
                compoundAdmetMapper::selectByInchikeys,
                compoundAdmetMapper::batchInsertCompoundAdmet,
                batch -> batch.forEach(compoundAdmetMapper::updateCompoundAdmet));
    }
}
