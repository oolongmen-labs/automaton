package net.oolongmen.automaton.task;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;

/** 先进先出任务队列，引擎一次只跑队首。 */
public final class TaskQueue {
    private final Deque<Task> tasks = new ArrayDeque<>();

    public void add(Task task) {
        tasks.addLast(task);
    }

    public void addAll(Collection<? extends Task> all) {
        tasks.addAll(all);
    }

    public Task peek() {
        return tasks.peekFirst();
    }

    public Task poll() {
        return tasks.pollFirst();
    }

    public void clear() {
        tasks.clear();
    }

    public int size() {
        return tasks.size();
    }

    public boolean isEmpty() {
        return tasks.isEmpty();
    }
}
