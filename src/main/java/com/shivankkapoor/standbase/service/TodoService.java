package com.shivankkapoor.standbase.service;

import com.shivankkapoor.standbase.dto.request.CreateTodoRequestDTO;
import com.shivankkapoor.standbase.dto.request.UpdateTodoRequestDTO;
import com.shivankkapoor.standbase.dto.response.TodoSummaryResponseDTO;
import com.shivankkapoor.standbase.model.Todo;
import com.shivankkapoor.standbase.repository.TodoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

@Service
public class TodoService {

    private final TodoRepository todoRepository;

    public TodoService(TodoRepository todoRepository) {
        this.todoRepository = todoRepository;
    }

    @Transactional
    public Todo createTodo(UUID userId, CreateTodoRequestDTO dto) {
        LocalDate entryDate = dto.getEntryDate();
        if (dto.getParentId() != null) {
            Todo parent = todoRepository.findById(dto.getParentId())
                    .filter(t -> t.getUserId().equals(userId))
                    .orElseThrow(() -> new InvalidTodoException("Parent todo not found"));
            if (parent.getParentId() != null) {
                throw new InvalidTodoException("A child todo cannot have its own children");
            }
            // A child always lives on its parent's date
            entryDate = parent.getEntryDate();
        }
        Todo todo = new Todo();
        todo.setUserId(userId);
        todo.setEntryDate(entryDate);
        todo.setContent(dto.getContent());
        todo.setCompleted(false);
        todo.setParentId(dto.getParentId());
        todo.setPosition(nextPosition(userId, entryDate, dto.getParentId()));
        todo.setCreatedAt(OffsetDateTime.now());
        return todoRepository.save(todo);
    }

    public List<Todo> getTodos(UUID userId, LocalDate date) {
        return todoRepository.findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(userId, date);
    }

    @Transactional
    public Optional<Todo> updateTodo(UUID id, UUID userId, UpdateTodoRequestDTO dto) {
        return todoRepository.findById(id)
                .filter(t -> t.getUserId().equals(userId))
                .map(todo -> {
                    boolean moving = dto.getEntryDate() != null && !dto.getEntryDate().equals(todo.getEntryDate());
                    if (moving && todo.getParentId() != null) {
                        throw new InvalidTodoException("A child todo cannot be moved without its parent");
                    }
                    if (dto.getContent() != null) todo.setContent(dto.getContent());
                    if (dto.getCompleted() != null) todo.setCompleted(dto.getCompleted());
                    if (dto.getCancelled() != null) todo.setCancelled(dto.getCancelled());

                    boolean completing = Boolean.TRUE.equals(dto.getCompleted());
                    if (todo.getParentId() == null && (completing || moving)) {
                        List<Todo> children = childrenOf(todo);
                        if (completing) {
                            children.stream()
                                    .filter(c -> !c.isCancelled())
                                    .forEach(c -> c.setCompleted(true));
                        }
                        if (moving) {
                            children.forEach(c -> c.setEntryDate(dto.getEntryDate()));
                        }
                        todoRepository.saveAll(children);
                    }
                    if (moving) {
                        todo.setPosition(nextPosition(userId, dto.getEntryDate(), null));
                        todo.setEntryDate(dto.getEntryDate());
                    }
                    return todoRepository.save(todo);
                });
    }

    @Transactional
    public boolean deleteTodo(UUID id, UUID userId) {
        Optional<Todo> todo = todoRepository.findById(id).filter(t -> t.getUserId().equals(userId));
        if (todo.isEmpty()) return false;
        todoRepository.deleteById(id);
        return true;
    }

    public List<TodoSummaryResponseDTO> getTodoSummary(UUID userId, LocalDate from, LocalDate to) {
        List<Todo> todos = todoRepository.findByUserIdAndEntryDateBetween(userId, from, to);
        Set<UUID> cancelledIds = todos.stream()
                .filter(Todo::isCancelled)
                .map(Todo::getId)
                .collect(Collectors.toSet());
        return todos.stream()
                .collect(Collectors.groupingBy(Todo::getEntryDate))
                .entrySet().stream()
                .map(e -> {
                    TodoSummaryResponseDTO dto = new TodoSummaryResponseDTO();
                    dto.setDate(e.getKey());
                    dto.setAllCompleted(e.getValue().stream().allMatch(t -> t.isCompleted() || t.isCancelled()
                            || cancelledIds.contains(t.getParentId())));
                    return dto;
                })
                .sorted(Comparator.comparing(TodoSummaryResponseDTO::getDate))
                .toList();
    }

    @Transactional
    public List<Todo> reorderTodos(UUID userId, List<UUID> ids) {
        Map<UUID, Todo> todoMap = StreamSupport.stream(todoRepository.findAllById(ids).spliterator(), false)
                .filter(t -> t.getUserId().equals(userId))
                .collect(Collectors.toMap(Todo::getId, t -> t));
        boolean mixedGroups = todoMap.values().stream()
                .map(todo -> Arrays.asList(todo.getEntryDate(), todo.getParentId()))
                .distinct()
                .count() > 1;
        if (mixedGroups) {
            throw new InvalidTodoException("Only todos with the same date and parent can be reordered together");
        }
        List<Todo> toSave = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            Todo todo = todoMap.get(ids.get(i));
            if (todo != null) {
                todo.setPosition(i);
                toSave.add(todo);
            }
        }
        List<Todo> saved = new ArrayList<>();
        todoRepository.saveAll(toSave).forEach(saved::add);
        return saved;
    }

    private List<Todo> childrenOf(Todo parent) {
        return todoRepository.findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(parent.getUserId(), parent.getEntryDate())
                .stream()
                .filter(t -> parent.getId().equals(t.getParentId()))
                .toList();
    }

    /** One past the highest position among siblings, so gaps left by deletes never cause duplicates. */
    private int nextPosition(UUID userId, LocalDate date, UUID parentId) {
        return todoRepository.findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(userId, date)
                .stream()
                .filter(t -> Objects.equals(t.getParentId(), parentId))
                .mapToInt(Todo::getPosition)
                .max()
                .orElse(-1) + 1;
    }
}
