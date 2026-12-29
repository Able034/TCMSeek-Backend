package com.tcmseek.webmanage.excel;

import com.tcmseek.common.exception.ServiceException;
import com.tcmseek.webmanage.domain.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 管理端导入白名单。路径、类型、表名和业务键全部来自服务端，不能从请求指定 SQL 标识符。 */
public enum ImportModule {
    ADMET("admetwebmanage", CompoundAdmet.class, "compound_admet", "inchikey"),
    COMPOUND_TARGET("cbbrelwebmanage", CompoundTargetRel.class, "compound_target_rel", "inchikey tcmTarId source", "inchikey tcmTarId"),
    COMPOUND_RNA("cTwebmanage", CompoundTranscriptomics.class, "compound_transcriptomics", "inchikey geneEntrezId", "inchikey"),
    HERB("herbswebmanage", CoreTcmHerbs.class, "core_tcm_herbs", "tcmHerbId", "tcmHerbId herbNameZh"),
    OTHER_HERB("otherherbswebmanage", OtherTcmHerbs.class, "other_tcm_herbs", "tcmHerb2Id"),
    COMPOUND("compoundswebmanage", TcmCompounds.class, "tcm_compounds", "inchikey"),
    TARGET("targetswebmanage", Targets.class, "targets", "tcmTarId"),
    DISEASE("diseaseswebmanage", Diseases.class, "diseases", "diseaseId"),
    PRESCRIPTION("prescriptionswebmanage", TcmPrescriptions.class, "tcm_prescriptions", "tcmPrescriptionId"),
    SYMPTOM("tcmsymptomswebmanage", TcmSymptoms.class, "tcm_symptoms", "tcmSymptomId", "tcmSymptomId symptomNameZh"),
    SYNDROME("tcmsyndromeswebmanage", TcmSyndromes.class, "tcm_syndromes", "tcmSyndromeId", "tcmSyndromeId syndromeNameZh"),
    WM_SYMPTOM("symptomswebmanage", WmSymptoms.class, "wm_symptoms", "wmSymptomId"),
    PHENOTYPE("phenotypeswebmanage", Phenotypes.class, "phenotypes", "phenotypeId", "phenotypeId phenotypeName"),
    PATHWAY("pathwayswebmanage", Pathways.class, "pathways", "pathwayId", "pathwayId name"),
    MEDICAL_CASE("tcmcaseswebmanage", MedicalCases.class, "medical_cases", "medCaseId"),
    HERB_COMPOUND("hcrelwebmanage", HerbCompoundRel.class, "herb_compound_rel", "tcmHerbId inchikey source", "tcmHerbId inchikey"),
    HERB_DISEASE("hdrel", HerbDiseaseRel.class, "herb_disease_rel", "tcmHerbId diseaseId"),
    HERB_SYMPTOM("htcmzrel", HerbSymptomRel.class, "herb_symptom_rel", "tcmHerbId tcmSymptomId"),
    HERB_SYNDROME("hzrelwebmanage", HerbSyndromeRel.class, "herb_syndrome_rel", "tcmHerbId tcmSyndromeId"),
    HERB_RNA("htrelwebmanage", HerbTranscriptomics.class, "herb_transcriptomics", "tcmHerbId geneName"),
    CASE_HERB("yahrelwebmanage", MedicalCaseHerbRel.class, "medical_case_herb_rel", "medCaseId tcmHerbId"),
    CASE_PRESCRIPTION("tcmmfrel", MedicalCasePrescriptionRel.class, "medical_case_prescription_rel", "medCaseId tcmPrescriptionId"),
    DISEASE_GENE("disgenewebmanage", DiseaseGeneRel.class, "disease_gene_rel", "tcmTarId diseaseId relation source", "tcmTarId diseaseId"),
    PATHWAY_TARGET("tlbbrelwebmanage", PathwayTargetRel.class, "pathway_target_rel", "pathwayId tcmTarId"),
    PHENOTYPE_TARGET("bxbbrelwebmanage", PhenotypeTargetRel.class, "phenotype_target_rel", "phenotypeId tcmTarId"),
    PRESCRIPTION_HERB("fhrelwebmanage", PrescriptionCoreHerbRel.class, "prescription_core_herb_rel", "tcmPrescriptionId tcmHerbId"),
    PRESCRIPTION_OTHER_HERB("fohrelwebmanage", PrescriptionOtherHerbRel.class, "prescription_other_herb_rel", "tcmPrescriptionId tcmHerb2Id"),
    PRESCRIPTION_DISEASE("fjjbrel", PrescriptionDiseaseRel.class, "prescription_disease_rel", "tcmPrescriptionId diseaseId"),
    PRESCRIPTION_SYMPTOM("fjtcmzzrel", PrescriptionSymptomRel.class, "prescription_symptom_rel", "tcmPrescriptionId tcmSymptomId"),
    PRESCRIPTION_SYNDROME("fjzhrel", PrescriptionSyndromeRel.class, "prescription_syndrome_rel", "tcmPrescriptionId tcmSyndromeId"),
    PRESCRIPTION_RNA("ftrelwebmanage", PrescriptionTranscriptomics.class, "prescription_transcriptomics", "tcmPrescriptionId geneName"),
    SYNDROME_GENE("zhjyrel", SyndromeGeneRel.class, "syndrome_gene_rel", "tcmSyndromeId tcmTarId"),
    SYNDROME_SYMPTOM("zhtcmzzrel", SyndromeSymptomRel.class, "syndrome_symptom_rel", "tcmSyndromeId tcmSymptomId"),
    TCM_WM_SYMPTOM("tcmwmzzrel", TcmWmSymptomRel.class, "tcm_wm_symptom_rel", "tcmSymptomId wmSymptomId"),
    WM_SYMPTOM_GENE("wxjyrel", WmSymptomGeneRel.class, "wm_symptom_gene_rel", "wmSymptomId tcmTarId");

    private final String path;
    final Class<?> type;
    final String table;
    final List<String> keys;
    final List<String> required;

    ImportModule(String path, Class<?> type, String table, String keys) {
        this(path, type, table, keys, keys);
    }

    ImportModule(String path, Class<?> type, String table, String keys, String required) {
        this.path = path;
        this.type = type;
        this.table = table;
        this.keys = Collections.unmodifiableList(Arrays.asList(keys.split(" ")));
        this.required = Collections.unmodifiableList(Arrays.asList(required.split(" ")));
    }

    public static ImportModule resolve(String path) {
        for (ImportModule module : values()) {
            if (module.path.equals(path)) {
                return module;
            }
        }
        throw new ServiceException("该模块未开放 Excel 导入");
    }

    public String permission() {
        // 保留已上线的两个 excelinput 权限，其余沿用化合物转录组的 import 约定。
        return "webmanage:" + path + (this == ADMET || this == COMPOUND_TARGET ? ":excelinput" : ":import");
    }
}
