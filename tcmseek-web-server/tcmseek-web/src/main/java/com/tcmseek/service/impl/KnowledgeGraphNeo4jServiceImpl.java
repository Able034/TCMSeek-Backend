package com.tcmseek.service.impl;

import com.tcmseek.common.annotation.DataSource;
import com.tcmseek.common.enums.DataSourceType;
import com.tcmseek.common.utils.Neo4jTypeMapper;
import com.tcmseek.pojo.entity.GraphResult;
import com.tcmseek.pojo.entity.Neo4jGraphData;
import com.tcmseek.service.KnowledgeGraphNeo4jService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.neo4j.driver.Value;
import org.neo4j.driver.types.Node;
import org.neo4j.driver.types.Path;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.stream.StreamSupport;
import java.util.stream.Collectors;

@Service
@Slf4j
@DataSource(DataSourceType.NEO4J)
public class KnowledgeGraphNeo4jServiceImpl implements KnowledgeGraphNeo4jService {

    private final Neo4jTypeMapper typeMapper;
    private final Neo4jClient neo4jClient;

    @Autowired
    public KnowledgeGraphNeo4jServiceImpl(Neo4jTypeMapper typeMapper,
                                          Neo4jClient neo4jClient) {
        this.typeMapper = typeMapper;
        this.neo4jClient = neo4jClient;
    }

    @Transactional
    public GraphResult buildKnowledgeGraph(String centerType, String centerId, String relations) {
        // 参数校验
        validateParameters(centerType, centerId, relations);

        // 类型转换
        List<String> relationTypes = Arrays.stream(relations.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());

        // 构建查询参数
        String centerLabel = typeMapper.getCenterLabel(centerType);
        String idProperty = typeMapper.getIdProperty(centerType);
        List<String> validRelations = typeMapper.getValidRelations(centerType, relationTypes);
        List<String> targetLabels = typeMapper.getTargetLabels(relationTypes);

        log.info("使用Neo4jClient查询知识图谱 - 中心节点: {}, ID: {}, 关系: {}",
                centerLabel, centerId, validRelations);

        return executeGraphQuery(centerLabel, idProperty, centerId, validRelations, targetLabels);
    }

    @Override
    public List<Map<String, Object>> searchCenterNodes(String centerType, String keyword, int limit) {
        String label = typeMapper.getCenterLabel(centerType);
        String id = "node." + typeMapper.getIdProperty(centerType);
        if (StringUtils.isBlank(keyword)) {
            return List.of();
        }
        List<String> names = typeMapper.getNameProperties(centerType).stream()
                .map(property -> "toString(node." + property + ")")
                .collect(Collectors.toList());
        String candidates = String.join(", ", names) + ", toString(" + id + ")";
        String query = "MATCH (node:" + label + ") "
                + "WHERE " + id + " IS NOT NULL "
                + "AND any(value IN [" + candidates + "] WHERE toLower(value) CONTAINS $keyword) "
                + "RETURN DISTINCT toString(" + id + ") AS id, coalesce(" + candidates
                + ") AS name ORDER BY CASE WHEN toLower(name) = $keyword OR toLower(id) = $keyword THEN 0 ELSE 1 END, "
                + "name, id LIMIT $limit";
        return new ArrayList<>(neo4jClient.query(query)
                .bindAll(Map.of("keyword", keyword.trim().toLowerCase(Locale.ROOT),
                        "limit", Math.max(1, Math.min(limit, 50))))
                .fetch().all());
    }

    @Override
    @Transactional(readOnly = true)
    public Neo4jGraphData exploreGraph(String centerType, String centerId, String relations, int depth, int pathLimit) {
        validateParameters(centerType, centerId, relations);
        if (depth < 1 || depth > 3 || pathLimit < 1 || pathLimit > 250) {
            throw new IllegalArgumentException("深度须为 1–3，路径数量须为 1–250");
        }
        List<String> targets = Arrays.stream(relations.split(",")).map(String::trim)
                .filter(StringUtils::isNotEmpty).distinct().collect(Collectors.toList());
        String centerMatch = "MATCH (center:" + typeMapper.getCenterLabel(centerType) + " {"
                + typeMapper.getIdProperty(centerType) + ": $centerId}) ";
        Node center = neo4jClient.query(centerMatch + "RETURN center LIMIT 1")
                .bind(centerId).to("centerId").fetchAs(Node.class)
                .mappedBy((typeSystem, record) -> record.get("center").asNode()).one().orElse(null);
        Map<String, Neo4jGraphData.Node> nodes = new LinkedHashMap<>();
        Map<String, Neo4jGraphData.Edge> links = new LinkedHashMap<>();
        if (center == null) {
            return new Neo4jGraphData(List.of(), List.of(), false);
        }
        Node root = center;
        nodes.put(Long.toString(root.id()), toGraphNode(root, root.id()));
        boolean truncated = false;
        for (String targetType : targets) {
            for (int hops = 1; hops <= depth; hops++) {
                List<String> patterns = buildPathPatterns(centerType, targetType, hops);
                if (patterns.isEmpty()) continue;
                String branches = patterns.stream()
                        .map(pattern -> "WITH center MATCH path = (center)" + pattern + " "
                                + "WHERE all(node IN nodes(path) WHERE single(other IN nodes(path) WHERE other = node)) "
                                + "RETURN path")
                        .collect(Collectors.joining(" UNION ALL "));
                String query = "MATCH (center) WHERE id(center) = $neoId "
                        + "CALL { " + branches + " } RETURN path LIMIT $limit";
                List<Path> paths = new ArrayList<>(neo4jClient.query(query)
                        .bindAll(Map.of("neoId", root.id(), "limit", pathLimit + 1))
                        .fetchAs(Path.class).mappedBy((typeSystem, record) -> record.get("path").asPath()).all());
                truncated |= paths.size() > pathLimit;
                for (Path path : paths.subList(0, Math.min(paths.size(), pathLimit))) {
                    for (Path.Segment segment : path) {
                        nodes.computeIfAbsent(Long.toString(segment.start().id()), id -> toGraphNode(segment.start(), root.id()));
                        nodes.computeIfAbsent(Long.toString(segment.end().id()), id -> toGraphNode(segment.end(), root.id()));
                        var edge = segment.relationship();
                        String edgeId = Long.toString(edge.id());
                        links.putIfAbsent(edgeId, new Neo4jGraphData.Edge(edgeId, Long.toString(edge.startNodeId()),
                                Long.toString(edge.endNodeId()), edge.type(), edge.asMap(Value::asObject)));
                    }
                }
            }
        }
        return new Neo4jGraphData(new ArrayList<>(nodes.values()), new ArrayList<>(links.values()), truncated);
    }

    private List<String> buildPathPatterns(String source, String target, int hops) {
        if (hops == 1) {
            List<String> relations = typeMapper.getValidRelations(source, List.of(target));
            return relations.isEmpty() ? List.of() : List.of(pathStep(relations, target));
        }
        List<String> patterns = new ArrayList<>();
        for (String intermediate : typeMapper.getConnectedTypes(source)) {
            if (hops == 2 && !typeMapper.getConnectedTypes(intermediate).contains(target)) {
                continue;
            }
            String step = pathStep(typeMapper.getValidRelations(source, List.of(intermediate)), intermediate);
            for (String remaining : buildPathPatterns(intermediate, target, hops - 1)) {
                patterns.add(step + remaining);
            }
        }
        return patterns;
    }

    private String pathStep(List<String> relations, String targetType) {
        return "-[:" + String.join("|", relations) + "]- (:" + typeMapper.getCenterLabel(targetType) + ")";
    }

    private Neo4jGraphData.Node toGraphNode(Node node, long centerId) {
        String id = Long.toString(node.id());
        List<String> labels = StreamSupport.stream(node.labels().spliterator(), false).collect(Collectors.toList());
        Map<String, Object> properties = node.asMap(Value::asObject);
        String type = typeMapper.getTypeForLabels(labels);
        Object entityId = type == null ? null : properties.get(typeMapper.getIdProperty(type));
        List<String> names = type == null ? List.of("name", "name_zh", "title") : typeMapper.getNameProperties(type);
        String name = names.stream()
                .map(properties::get)
                .filter(value -> value != null && StringUtils.isNotBlank(value.toString()))
                .map(Object::toString)
                .findFirst().orElse(entityId == null ? id : entityId.toString());
        return new Neo4jGraphData.Node(id, entityId == null ? null : entityId.toString(),
                name, type, node.id() == centerId, labels, properties);
    }

    private GraphResult executeGraphQuery(String centerLabel, String idProperty,
                                          String centerId, List<String> validRelations,
                                          List<String> targetLabels) {
        String query = buildCypherQuery(centerLabel, idProperty, targetLabels);
        Map<String, Object> parameters = Map.of("centerId", centerId, "relations", validRelations);
        return neo4jClient.query(query)
                    .bindAll(parameters)
                    .fetchAs(GraphResult.class)
                    .mappedBy((typeSystem, record) -> GraphResult.builder()
                            .centerNode(record.containsKey("centerNode")
                                    ? record.get("centerNode").asMap()
                                    : Map.of())
                            .relationships(record.containsKey("relationships")
                                    ? record.get("relationships").asList(value -> {
                                        Map<String, Object> relMap = value.asMap();
                                        return GraphResult.RelationshipData.builder()
                                                .relType((String) relMap.getOrDefault("relType", ""))
                                                .relProps(castToMap(relMap.get("relProps")))
                                                .targetNode(castToMap(relMap.get("targetNode")))
                                                .centerIsSource(Boolean.TRUE.equals(relMap.get("centerIsSource")))
                                                .build();
                                    })
                                    : List.of())
                            .build())
                    .one()
                    .orElse(new GraphResult());
    }

    /**
     * 构建Cypher查询语句
     */
    private String buildCypherQuery(String centerLabel, String idProperty, List<String> targetLabels) {
        String labelPredicate = buildTargetLabelPredicate(targetLabels);
        String centerProjection = buildNodeProjection("center");
        String targetProjection = buildNodeProjection("target");

        return "MATCH (center:" + centerLabel + ") " +
                "WHERE center." + idProperty + " = $centerId " +
                "OPTIONAL MATCH (center)-[r]-(target) " +
                "WHERE type(r) IN $relations " +
                "AND target IS NOT NULL " +
                labelPredicate +
                "WITH center, collect(CASE WHEN r IS NOT NULL THEN { " +
                "    relType: type(r), " +
                "    relProps: properties(r), " +
                "    centerIsSource: startNode(r) = center, " +
                "    targetNode: " + targetProjection +
                "} END) AS relationships " +
                "RETURN " + centerProjection + " AS centerNode, relationships";
    }

    private String buildTargetLabelPredicate(List<String> targetLabels) {
        if (targetLabels == null || targetLabels.isEmpty()) {
            return "";
        }
        String predicate = targetLabels.stream()
                .map(label -> "target:" + label)
                .collect(Collectors.joining(" OR "));
        return "AND (" + predicate + ") ";
    }

    private String buildNodeProjection(String expression) {
        return expression + "{ .*, _labels: labels(" + expression + ") }";
    }

    private void validateParameters(String centerType, String centerId, String relations) {
        if (StringUtils.isBlank(centerType)) {
            throw new IllegalArgumentException("中心节点类型不能为空");
        }
        if (StringUtils.isBlank(centerId)) {
            throw new IllegalArgumentException("中心节点ID不能为空");
        }
        if (StringUtils.isBlank(relations)) {
            throw new IllegalArgumentException("至少需要指定一种关系类型");
        }

        if (!typeMapper.isValidCenterType(centerType)) {
            throw new IllegalArgumentException("无效的中心节点类型: " + centerType);
        }

        Arrays.stream(relations.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .forEach(type -> {
                    if (!typeMapper.isValidRelationType(type)) {
                        throw new IllegalArgumentException("无效的关系类型: " + type);
                    }
                });
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castToMap(Object value) {
        if (value instanceof Map) {
            return (Map<String, Object>) value;
        }
        return Map.of();
    }
}
