package com.tcmseek.service;

import com.tcmseek.pojo.entity.GraphResult;
import com.tcmseek.pojo.entity.Neo4jGraphData;

import java.util.List;
import java.util.Map;

public interface KnowledgeGraphNeo4jService {
    /**
     * 构建知识图谱
     * @param centerType 中心节点类型
     * @param centerId 中心节点ID
     * @param relations 关系类型
     * @return 图谱数据
     */
    GraphResult buildKnowledgeGraph(String centerType, String centerId, String relations);

    Neo4jGraphData exploreGraph(String centerType, String centerId, String relations, int depth, int pathLimit);

    List<Map<String, Object>> searchCenterNodes(String centerType, String keyword, int limit);
}
