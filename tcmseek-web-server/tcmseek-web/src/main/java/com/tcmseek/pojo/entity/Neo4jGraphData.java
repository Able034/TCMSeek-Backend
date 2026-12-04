package com.tcmseek.pojo.entity;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;
import java.util.Map;

@Getter
@AllArgsConstructor
public class Neo4jGraphData {
    private final List<Node> nodes;
    private final List<Edge> links;
    private final boolean truncated;

    public int getNodeCount() {
        return nodes.size();
    }

    public int getEdgeCount() {
        return links.size();
    }

    @Getter
    @AllArgsConstructor
    public static class Node {
        private final String id;
        private final String entityId;
        private final String label;
        private final String type;
        private final boolean center;
        private final List<String> labels;
        private final Map<String, Object> properties;

        @JsonProperty("isCenter")
        public boolean isCenter() {
            return center;
        }
    }

    @Getter
    @AllArgsConstructor
    public static class Edge {
        private final String id;
        private final String source;
        private final String target;
        private final String relation;
        private final Map<String, Object> properties;
    }
}
