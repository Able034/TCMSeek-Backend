package com.tcmseek.ai.service;

import com.tcmseek.ai.dto.AiGraphData;
import com.tcmseek.ai.dto.GraphToolResult;
import com.tcmseek.ai.dto.ToolCallResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class AiGraphBuilderTest {

    private final AiGraphBuilder builder = new AiGraphBuilder();

    @Test
    void preservesDistinctPathsToTheSameTarget() {
        Map<String, Object> firstPath = Map.of(
                "herb", "人参", "compound", "成分一", "inchikey", "key-1", "target", "EGFR", "targetId", "id-1");
        Map<String, Object> secondPath = Map.of(
                "herb", "人参", "compound", "成分二", "inchikey", "key-2", "target", "EGFR", "targetId", "id-1");

        for (String queryType : List.of("herb_compound_targets", "herb_compound_targets_semantic")) {
            GraphToolResult rows = new GraphToolResult(queryType, 5, List.of(firstPath, firstPath, secondPath));
            AiGraphData graph = builder.build(List.of(new ToolCallResult("findHerbCompoundTargets", Map.of(), rows)));

            assertThat(graph.getMainName()).isEqualTo("人参");
            assertThat(graph.getDisplayedTargets()).isEqualTo(2);
            assertThat(graph.getTotalTargets()).isEqualTo(5);
            assertThat(graph.getNodes()).extracting(AiGraphData.GraphNode::getId)
                    .containsExactly("herb:人参", "compound:key-1", "target:id-1", "compound:key-2");
            assertThat(graph.getEdges())
                    .extracting(AiGraphData.GraphEdge::getSource, AiGraphData.GraphEdge::getTarget, AiGraphData.GraphEdge::getType)
                    .containsExactly(
                            tuple("herb:人参", "compound:key-1", "contains"),
                            tuple("compound:key-1", "target:id-1", "targets"),
                            tuple("herb:人参", "compound:key-2", "contains"),
                            tuple("compound:key-2", "target:id-1", "targets"));
        }
    }
}
