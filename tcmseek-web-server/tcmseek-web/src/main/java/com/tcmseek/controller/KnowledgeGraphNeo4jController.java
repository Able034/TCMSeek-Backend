package com.tcmseek.controller;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.tcmseek.common.annotation.Anonymous;
import com.tcmseek.pojo.entity.GraphResult;
import com.tcmseek.pojo.entity.Neo4jGraphData;
import com.tcmseek.pojo.vo.GraphEdgeVO;
import com.tcmseek.pojo.vo.GraphNodeVO;
import com.tcmseek.service.KnowledgeGraphNeo4jService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/tcmseek/knowledge-graph-neo4j")
@Api(tags = "知识图谱接口")
@Anonymous
public class KnowledgeGraphNeo4jController {

    @Autowired
    private KnowledgeGraphNeo4jService knowledgeGraphService;

    @GetMapping("/build")
    @ApiOperation("构建知识图谱")
    public ResponseEntity<?> buildGraph(
            @RequestParam String centerType,
            @RequestParam String centerId,
            @RequestParam String relations,
            @RequestParam(defaultValue = "raw") String format,
            @RequestParam(defaultValue = "1") int depth,
            @RequestParam(defaultValue = "24") int pathLimit) {
        if ("graph".equals(format)) {
            return ResponseEntity.ok(knowledgeGraphService.exploreGraph(centerType, centerId, relations, depth, pathLimit));
        }
        GraphResult graph = knowledgeGraphService.buildKnowledgeGraph(centerType, centerId, relations);
        return ResponseEntity.ok(graph);
    }

    @GetMapping("/search-center")
    @ApiOperation("搜索 Neo4j 图谱中心节点")
    public List<Map<String, Object>> searchCenterNodes(
            @RequestParam String centerType,
            @RequestParam String keyword,
            @RequestParam(defaultValue = "20") int limit) {
        return knowledgeGraphService.searchCenterNodes(centerType, keyword, limit);
    }

    @GetMapping("/export")
    @ApiOperation("导出 Neo4j 图谱节点和关系")
    public void exportGraph(HttpServletResponse response,
                            @RequestParam String centerType,
                            @RequestParam String centerId,
                            @RequestParam String relations,
                            @RequestParam(defaultValue = "1") int depth,
                            @RequestParam(defaultValue = "24") int pathLimit) throws IOException {
        Neo4jGraphData data = knowledgeGraphService.exploreGraph(centerType, centerId, relations, depth, pathLimit);
        if (data.getNodes().isEmpty()) {
            response.sendError(HttpStatus.NOT_FOUND.value());
            return;
        }
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=knowledge-graph-neo4j.xlsx");
        try (ExcelWriter writer = EasyExcel.write(response.getOutputStream()).autoCloseStream(false).build()) {
            List<GraphNodeVO> nodes = new ArrayList<>();
            List<GraphEdgeVO> edges = new ArrayList<>();
            for (Neo4jGraphData.Node node : data.getNodes()) {
                nodes.add(new GraphNodeVO(node.getId(), node.getLabel(), node.getType(), node.isCenter(), node.getEntityId()));
            }
            for (Neo4jGraphData.Edge edge : data.getLinks()) {
                edges.add(new GraphEdgeVO(edge.getSource(), edge.getTarget(), edge.getRelation()));
            }
            writer.write(nodes, EasyExcel.writerSheet(0, "Nodes").head(GraphNodeVO.class).build());
            writer.write(edges, EasyExcel.writerSheet(1, "Relationships").head(GraphEdgeVO.class).build());
        }
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleInvalidQuery(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(Map.of("message", error.getMessage()));
    }
}
