package com.tcmseek.webmanage.service.impl;

import com.tcmseek.common.utils.poi.ExcelImportTemplate;
import com.tcmseek.webmanage.domain.CompoundTargetRel;
import com.tcmseek.webmanage.mapper.CompoundTargetRelMapper;
import com.tcmseek.webmanage.service.ICompoundTargetRelService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.List;

/**
 * 化合物-靶标关联Service业务层处理
 * 
 * @author Able
 * @date 2025-11-13
 */
@Service
public class CompoundTargetRelServiceImpl implements ICompoundTargetRelService 
{
    @Autowired
    private CompoundTargetRelMapper compoundTargetRelMapper;



    /**
     * 查询化合物-靶标关联
     * 
     * @param id 化合物-靶标关联主键
     * @return 化合物-靶标关联
     */
    @Override
    public CompoundTargetRel selectCompoundTargetRelById(Long id)
    {
        return compoundTargetRelMapper.selectCompoundTargetRelById(id);
    }

    /**
     * 查询化合物-靶标关联列表
     * 
     * @param compoundTargetRel 化合物-靶标关联
     * @return 化合物-靶标关联
     */
    @Override
    public List<CompoundTargetRel> selectCompoundTargetRelList(CompoundTargetRel compoundTargetRel)
    {
        return compoundTargetRelMapper.selectCompoundTargetRelList(compoundTargetRel);
    }

    /**
     * 新增化合物-靶标关联
     * 
     * @param compoundTargetRel 化合物-靶标关联
     * @return 结果
     */
    @Override
    public int insertCompoundTargetRel(CompoundTargetRel compoundTargetRel)
    {
        return compoundTargetRelMapper.insertCompoundTargetRel(compoundTargetRel);
    }

    /**
     * 修改化合物-靶标关联
     * 
     * @param compoundTargetRel 化合物-靶标关联
     * @return 结果
     */
    @Override
    public int updateCompoundTargetRel(CompoundTargetRel compoundTargetRel)
    {
        return compoundTargetRelMapper.updateCompoundTargetRel(compoundTargetRel);
    }

    /**
     * 批量删除化合物-靶标关联
     * 
     * @param ids 需要删除的化合物-靶标关联主键
     * @return 结果
     */
    @Override
    public int deleteCompoundTargetRelByIds(Long[] ids)
    {
        return compoundTargetRelMapper.deleteCompoundTargetRelByIds(ids);
    }

    /**
     * 删除化合物-靶标关联信息
     * 
     * @param id 化合物-靶标关联主键
     * @return 结果
     */
    @Override
    public int deleteCompoundTargetRelById(Long id)
    {
        return compoundTargetRelMapper.deleteCompoundTargetRelById(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ExcelImportTemplate.ImportResult excelinput(MultipartFile file) {
        return ExcelImportTemplate.importExcelByRows(file, CompoundTargetRel.class,
                Arrays.asList("inchikey", "tcmTarId"), Arrays.asList("inchikey", "tcmTarId", "source"),
                compoundTargetRelMapper::selectByCompositeKeys,
                compoundTargetRelMapper::batchInsertCompoundTargetRel,
                batch -> batch.forEach(compoundTargetRelMapper::updateCompoundTargetRel));
    }
}
