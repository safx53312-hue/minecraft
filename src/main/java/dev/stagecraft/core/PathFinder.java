package dev.stagecraft.core;

import java.util.*;

/** A* over block cells, with 1-block step-ups and drops of up to 3. */
public final class PathFinder {
    private PathFinder() {}
    public interface Grid { boolean canStand(int x, int y, int z); }
    public record Cell(int x, int y, int z) {}
    private record Node(Cell cell, Node parent, double cost, double total) {}

    /** Returns the path excluding the start cell, or an empty list when none is found within the budget. */
    public static List<Cell> find(Grid grid, Cell start, Cell goal, int maxNodes) {
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::total));
        Map<Cell, Double> best = new HashMap<>();
        open.add(new Node(start, null, 0, h(start, goal)));
        best.put(start, 0.0);
        int visited = 0;
        while (!open.isEmpty() && visited++ < maxNodes) {
            Node n = open.poll();
            Cell c = n.cell();
            if (c.equals(goal) || (Math.abs(c.x() - goal.x()) + Math.abs(c.z() - goal.z()) == 0 && Math.abs(c.y() - goal.y()) <= 1)) {
                LinkedList<Cell> path = new LinkedList<>();
                for (Node at = n; at.parent() != null; at = at.parent()) path.addFirst(at.cell());
                return path;
            }
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                // no corner cutting on diagonals
                if (dx != 0 && dz != 0 && (!grid.canStand(c.x() + dx, c.y(), c.z()) || !grid.canStand(c.x(), c.y(), c.z() + dz))) continue;
                for (int dy = 1; dy >= -3; dy--) {
                    int x = c.x() + dx, y = c.y() + dy, z = c.z() + dz;
                    if (!grid.canStand(x, y, z)) continue;
                    Cell next = new Cell(x, y, z);
                    double cost = n.cost() + (dx != 0 && dz != 0 ? 1.414 : 1) + Math.abs(dy) * 0.5;
                    if (cost < best.getOrDefault(next, Double.MAX_VALUE)) {
                        best.put(next, cost);
                        open.add(new Node(next, n, cost, cost + h(next, goal)));
                    }
                    break;
                }
            }
        }
        return List.of();
    }
    private static double h(Cell a, Cell b) {
        return Math.sqrt(Math.pow(a.x() - b.x(), 2) + Math.pow(a.y() - b.y(), 2) + Math.pow(a.z() - b.z(), 2));
    }
}
