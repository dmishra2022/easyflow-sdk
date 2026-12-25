package com.easyflow.planner;

import com.easyflow.serialization.EdgeDefinition;
import com.easyflow.serialization.FlowDefinition;
import com.easyflow.serialization.NodeDefinition;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Suggests canvas coordinates for a {@link FlowDefinition} so a designer
 * can show a generated plan without a client-side layout pass.
 *
 * <p>Nodes are placed in columns by breadth-first depth from the start
 * node (the first declared node); nodes unreachable from the start get
 * their own trailing column. Back-edges (agent loops) do not move a node
 * further right.</p>
 */
public final class PlanLayout {

    public static final int COLUMN_WIDTH = 300;
    public static final int ROW_HEIGHT = 160;

    private PlanLayout() {}

    public static Map<String, Object> layered(FlowDefinition definition) {
        Map<String, Object> positions = new LinkedHashMap<>();
        Map<String, Object> layout = new LinkedHashMap<>();
        layout.put("nodes", positions);
        layout.put("viewport", Map.of("x", 0, "y", 0, "zoom", 1));
        if (definition == null || definition.getNodes().isEmpty()) return layout;

        Map<String, List<String>> outgoing = new HashMap<>();
        for (EdgeDefinition e : definition.getEdges()) {
            outgoing.computeIfAbsent(e.getFrom(), k -> new ArrayList<>()).add(e.getTo());
        }

        Map<String, Integer> depth = new LinkedHashMap<>();
        String start = definition.getNodes().get(0).getId();
        Deque<String> queue = new ArrayDeque<>();
        depth.put(start, 0);
        queue.add(start);
        while (!queue.isEmpty()) {
            String id = queue.poll();
            for (String next : outgoing.getOrDefault(id, List.of())) {
                if (!depth.containsKey(next)) {
                    depth.put(next, depth.get(id) + 1);
                    queue.add(next);
                }
            }
        }
        int trailing = depth.values().stream().mapToInt(Integer::intValue).max().orElse(0) + 1;

        Map<Integer, Integer> rowsUsed = new HashMap<>();
        for (NodeDefinition n : definition.getNodes()) {
            int col = depth.getOrDefault(n.getId(), trailing);
            int row = rowsUsed.merge(col, 1, Integer::sum) - 1;
            positions.put(n.getId(), Map.of("x", col * COLUMN_WIDTH, "y", row * ROW_HEIGHT));
        }
        return layout;
    }
}
