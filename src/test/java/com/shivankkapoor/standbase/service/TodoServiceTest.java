package com.shivankkapoor.standbase.service;

import com.shivankkapoor.standbase.dto.request.CreateTodoRequestDTO;
import com.shivankkapoor.standbase.dto.request.UpdateTodoRequestDTO;
import com.shivankkapoor.standbase.dto.response.TodoSummaryResponseDTO;
import com.shivankkapoor.standbase.model.Todo;
import com.shivankkapoor.standbase.repository.TodoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TodoServiceTest {

    private TodoRepository todoRepository;
    private TodoService todoService;

    private static final UUID USER_ID = UUID.randomUUID();
    private static final LocalDate DATE = LocalDate.of(2026, 5, 26);

    @BeforeEach
    void setUp() {
        todoRepository = mock(TodoRepository.class);
        todoService = new TodoService(todoRepository);
    }

    private Todo buildTodo(UUID id, UUID userId, int position) {
        Todo todo = new Todo();
        todo.setId(id);
        todo.setUserId(userId);
        todo.setEntryDate(DATE);
        todo.setContent("Task " + position);
        todo.setCompleted(false);
        todo.setPosition(position);
        todo.setCreatedAt(OffsetDateTime.now());
        return todo;
    }

    @Test
    void createTodo_firstTodo_positionIsZero() {
        when(todoRepository.findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(USER_ID, DATE))
                .thenReturn(List.of());
        Todo saved = buildTodo(UUID.randomUUID(), USER_ID, 0);
        when(todoRepository.save(any())).thenReturn(saved);

        CreateTodoRequestDTO dto = new CreateTodoRequestDTO();
        dto.setEntryDate(DATE);
        dto.setContent("Task 0");

        Todo result = todoService.createTodo(USER_ID, dto);
        assertThat(result.getPosition()).isEqualTo(0);
    }

    @Test
    void createTodo_appendsAtEnd() {
        Todo existing = buildTodo(UUID.randomUUID(), USER_ID, 0);
        when(todoRepository.findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(USER_ID, DATE))
                .thenReturn(List.of(existing));
        Todo saved = buildTodo(UUID.randomUUID(), USER_ID, 1);
        when(todoRepository.save(any())).thenAnswer(inv -> {
            Todo t = inv.getArgument(0);
            assertThat(t.getPosition()).isEqualTo(1);
            return saved;
        });

        CreateTodoRequestDTO dto = new CreateTodoRequestDTO();
        dto.setEntryDate(DATE);
        dto.setContent("Task 1");

        todoService.createTodo(USER_ID, dto);
        verify(todoRepository).save(any());
    }

    @Test
    void getTodos_returnsRepositoryResults() {
        List<Todo> todos = List.of(buildTodo(UUID.randomUUID(), USER_ID, 0));
        when(todoRepository.findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(USER_ID, DATE))
                .thenReturn(todos);

        assertThat(todoService.getTodos(USER_ID, DATE)).isEqualTo(todos);
    }

    @Test
    void updateTodo_ownerCanUpdateContent() {
        UUID id = UUID.randomUUID();
        Todo todo = buildTodo(id, USER_ID, 0);
        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));
        when(todoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setContent("Updated content");

        Optional<Todo> result = todoService.updateTodo(id, USER_ID, dto);
        assertThat(result).isPresent();
        assertThat(result.get().getContent()).isEqualTo("Updated content");
    }

    @Test
    void updateTodo_ownerCanToggleCompleted() {
        UUID id = UUID.randomUUID();
        Todo todo = buildTodo(id, USER_ID, 0);
        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));
        when(todoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setCompleted(true);

        Optional<Todo> result = todoService.updateTodo(id, USER_ID, dto);
        assertThat(result).isPresent();
        assertThat(result.get().isCompleted()).isTrue();
    }

    @Test
    void updateTodo_ownerCanCancelAndRestore() {
        UUID id = UUID.randomUUID();
        Todo todo = buildTodo(id, USER_ID, 0);
        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));
        when(todoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        UpdateTodoRequestDTO cancel = new UpdateTodoRequestDTO();
        cancel.setCancelled(true);
        assertThat(todoService.updateTodo(id, USER_ID, cancel).get().isCancelled()).isTrue();

        UpdateTodoRequestDTO restore = new UpdateTodoRequestDTO();
        restore.setCancelled(false);
        assertThat(todoService.updateTodo(id, USER_ID, restore).get().isCancelled()).isFalse();
    }

    @Test
    void updateTodo_cancelledNull_leavesCancelledUnchanged() {
        UUID id = UUID.randomUUID();
        Todo todo = buildTodo(id, USER_ID, 0);
        todo.setCancelled(true);
        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));
        when(todoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setCompleted(true);

        assertThat(todoService.updateTodo(id, USER_ID, dto).get().isCancelled()).isTrue();
    }

    @Test
    void updateTodo_nonOwnerCannotCancel() {
        UUID id = UUID.randomUUID();
        Todo todo = buildTodo(id, UUID.randomUUID(), 0);
        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setCancelled(true);

        assertThat(todoService.updateTodo(id, USER_ID, dto)).isEmpty();
        assertThat(todo.isCancelled()).isFalse();
    }

    @Test
    void updateTodo_nullFieldsAreIgnored() {
        UUID id = UUID.randomUUID();
        Todo todo = buildTodo(id, USER_ID, 0);
        todo.setContent("Original");
        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));
        when(todoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO(); // both fields null

        Optional<Todo> result = todoService.updateTodo(id, USER_ID, dto);
        assertThat(result).isPresent();
        assertThat(result.get().getContent()).isEqualTo("Original");
        assertThat(result.get().isCompleted()).isFalse();
    }

    @Test
    void updateTodo_entryDate_movesToTargetDateAndAppendsPosition() {
        UUID id = UUID.randomUUID();
        LocalDate targetDate = DATE.plusDays(1);
        Todo todo = buildTodo(id, USER_ID, 2);
        Todo existing = buildTodo(UUID.randomUUID(), USER_ID, 0);
        existing.setEntryDate(targetDate);

        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));
        when(todoRepository.findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(USER_ID, targetDate))
                .thenReturn(List.of(existing));
        when(todoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setEntryDate(targetDate);

        Optional<Todo> result = todoService.updateTodo(id, USER_ID, dto);
        assertThat(result).isPresent();
        assertThat(result.get().getEntryDate()).isEqualTo(targetDate);
        assertThat(result.get().getPosition()).isEqualTo(1);
    }

    @Test
    void updateTodo_entryDate_emptyTargetDay_positionIsZero() {
        UUID id = UUID.randomUUID();
        LocalDate targetDate = DATE.plusDays(1);
        Todo todo = buildTodo(id, USER_ID, 0);

        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));
        when(todoRepository.findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(USER_ID, targetDate))
                .thenReturn(List.of());
        when(todoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setEntryDate(targetDate);

        Optional<Todo> result = todoService.updateTodo(id, USER_ID, dto);
        assertThat(result).isPresent();
        assertThat(result.get().getEntryDate()).isEqualTo(targetDate);
        assertThat(result.get().getPosition()).isEqualTo(0);
    }

    @Test
    void updateTodo_nullEntryDate_dateUnchanged() {
        UUID id = UUID.randomUUID();
        Todo todo = buildTodo(id, USER_ID, 0);
        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));
        when(todoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO(); // entryDate is null

        Optional<Todo> result = todoService.updateTodo(id, USER_ID, dto);
        assertThat(result).isPresent();
        assertThat(result.get().getEntryDate()).isEqualTo(DATE);
        verify(todoRepository, never())
                .findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(any(), any());
    }

    @Test
    void updateTodo_differentUser_returnsEmpty() {
        UUID id = UUID.randomUUID();
        Todo todo = buildTodo(id, UUID.randomUUID(), 0); // owned by someone else
        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));

        Optional<Todo> result = todoService.updateTodo(id, USER_ID, new UpdateTodoRequestDTO());
        assertThat(result).isEmpty();
        verify(todoRepository, never()).save(any());
    }

    @Test
    void updateTodo_notFound_returnsEmpty() {
        UUID id = UUID.randomUUID();
        when(todoRepository.findById(id)).thenReturn(Optional.empty());

        Optional<Todo> result = todoService.updateTodo(id, USER_ID, new UpdateTodoRequestDTO());
        assertThat(result).isEmpty();
    }

    @Test
    void deleteTodo_ownerCanDelete_returnsTrue() {
        UUID id = UUID.randomUUID();
        Todo todo = buildTodo(id, USER_ID, 0);
        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));

        assertThat(todoService.deleteTodo(id, USER_ID)).isTrue();
        verify(todoRepository).deleteById(id);
    }

    @Test
    void deleteTodo_differentUser_returnsFalse() {
        UUID id = UUID.randomUUID();
        Todo todo = buildTodo(id, UUID.randomUUID(), 0); // owned by someone else
        when(todoRepository.findById(id)).thenReturn(Optional.of(todo));

        assertThat(todoService.deleteTodo(id, USER_ID)).isFalse();
        verify(todoRepository, never()).deleteById(any());
    }

    @Test
    void deleteTodo_notFound_returnsFalse() {
        UUID id = UUID.randomUUID();
        when(todoRepository.findById(id)).thenReturn(Optional.empty());

        assertThat(todoService.deleteTodo(id, USER_ID)).isFalse();
        verify(todoRepository, never()).deleteById(any());
    }

    @Test
    void reorderTodos_reassignsPositionsInOrder() {
        UUID id0 = UUID.randomUUID();
        UUID id1 = UUID.randomUUID();
        Todo todo0 = buildTodo(id0, USER_ID, 1);
        Todo todo1 = buildTodo(id1, USER_ID, 0);

        when(todoRepository.findAllById(any())).thenReturn(List.of(todo0, todo1));
        when(todoRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        List<Todo> result = todoService.reorderTodos(USER_ID, List.of(id0, id1));

        assertThat(result).hasSize(2);
        assertThat(result.stream().filter(t -> t.getId().equals(id0)).findFirst().get().getPosition()).isEqualTo(0);
        assertThat(result.stream().filter(t -> t.getId().equals(id1)).findFirst().get().getPosition()).isEqualTo(1);
    }

    @Test
    void getTodoSummary_onlyReturnsDatesWithTodos() {
        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = LocalDate.of(2026, 5, 31);
        Todo todo = buildTodo(UUID.randomUUID(), USER_ID, 0);
        when(todoRepository.findByUserIdAndEntryDateBetween(USER_ID, from, to)).thenReturn(List.of(todo));

        List<TodoSummaryResponseDTO> result = todoService.getTodoSummary(USER_ID, from, to);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getDate()).isEqualTo(DATE);
        assertThat(result.get(0).isAllCompleted()).isFalse();
    }

    @Test
    void getTodoSummary_allCompleted_whenAllTodosOnDayAreCompleted() {
        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = LocalDate.of(2026, 5, 31);
        Todo t1 = buildTodo(UUID.randomUUID(), USER_ID, 0);
        Todo t2 = buildTodo(UUID.randomUUID(), USER_ID, 1);
        t1.setCompleted(true);
        t2.setCompleted(true);
        when(todoRepository.findByUserIdAndEntryDateBetween(USER_ID, from, to)).thenReturn(List.of(t1, t2));

        List<TodoSummaryResponseDTO> result = todoService.getTodoSummary(USER_ID, from, to);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).isAllCompleted()).isTrue();
    }

    @Test
    void getTodoSummary_notAllCompleted_whenAnyTodoIsIncomplete() {
        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = LocalDate.of(2026, 5, 31);
        Todo t1 = buildTodo(UUID.randomUUID(), USER_ID, 0);
        Todo t2 = buildTodo(UUID.randomUUID(), USER_ID, 1);
        t1.setCompleted(true);
        t2.setCompleted(false);
        when(todoRepository.findByUserIdAndEntryDateBetween(USER_ID, from, to)).thenReturn(List.of(t1, t2));

        List<TodoSummaryResponseDTO> result = todoService.getTodoSummary(USER_ID, from, to);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).isAllCompleted()).isFalse();
    }

    @Test
    void getTodoSummary_allCompleted_whenRemainingTodosAreCancelled() {
        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = LocalDate.of(2026, 5, 31);
        Todo t1 = buildTodo(UUID.randomUUID(), USER_ID, 0);
        Todo t2 = buildTodo(UUID.randomUUID(), USER_ID, 1);
        t1.setCompleted(true);
        t2.setCancelled(true);
        when(todoRepository.findByUserIdAndEntryDateBetween(USER_ID, from, to)).thenReturn(List.of(t1, t2));

        List<TodoSummaryResponseDTO> result = todoService.getTodoSummary(USER_ID, from, to);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).isAllCompleted()).isTrue();
    }

    @Test
    void getTodoSummary_allCompleted_whenEveryTodoIsCancelled() {
        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = LocalDate.of(2026, 5, 31);
        Todo t1 = buildTodo(UUID.randomUUID(), USER_ID, 0);
        t1.setCancelled(true);
        when(todoRepository.findByUserIdAndEntryDateBetween(USER_ID, from, to)).thenReturn(List.of(t1));

        assertThat(todoService.getTodoSummary(USER_ID, from, to).get(0).isAllCompleted()).isTrue();
    }

    @Test
    void getTodoSummary_notAllCompleted_whenActiveTodoIsIncompleteAlongsideCancelled() {
        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = LocalDate.of(2026, 5, 31);
        Todo t1 = buildTodo(UUID.randomUUID(), USER_ID, 0);
        Todo t2 = buildTodo(UUID.randomUUID(), USER_ID, 1);
        t1.setCancelled(true);
        when(todoRepository.findByUserIdAndEntryDateBetween(USER_ID, from, to)).thenReturn(List.of(t1, t2));

        assertThat(todoService.getTodoSummary(USER_ID, from, to).get(0).isAllCompleted()).isFalse();
    }

    @Test
    void getTodoSummary_groupsByDate() {
        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = LocalDate.of(2026, 5, 31);
        LocalDate otherDate = LocalDate.of(2026, 5, 28);

        Todo t1 = buildTodo(UUID.randomUUID(), USER_ID, 0); // DATE
        Todo t2 = buildTodo(UUID.randomUUID(), USER_ID, 0); // otherDate
        t2.setEntryDate(otherDate);
        t2.setCompleted(true);

        when(todoRepository.findByUserIdAndEntryDateBetween(USER_ID, from, to)).thenReturn(List.of(t1, t2));

        List<TodoSummaryResponseDTO> result = todoService.getTodoSummary(USER_ID, from, to);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getDate()).isEqualTo(DATE);
        assertThat(result.get(1).getDate()).isEqualTo(otherDate);
    }

    @Test
    void getTodoSummary_emptyRange_returnsEmpty() {
        LocalDate from = LocalDate.of(2026, 5, 1);
        LocalDate to = LocalDate.of(2026, 5, 31);
        when(todoRepository.findByUserIdAndEntryDateBetween(USER_ID, from, to)).thenReturn(List.of());

        assertThat(todoService.getTodoSummary(USER_ID, from, to)).isEmpty();
    }

    @Test
    void reorderTodos_skipsIdsBelongingToOtherUsers() {
        UUID ownId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        Todo ownTodo = buildTodo(ownId, USER_ID, 0);
        Todo otherTodo = buildTodo(otherId, UUID.randomUUID(), 0);

        when(todoRepository.findAllById(any())).thenReturn(List.of(ownTodo, otherTodo));
        when(todoRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        List<Todo> result = todoService.reorderTodos(USER_ID, List.of(ownId, otherId));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo(ownId);
    }

    private Todo buildChild(Todo parent, int position) {
        Todo child = buildTodo(UUID.randomUUID(), parent.getUserId(), position);
        child.setParentId(parent.getId());
        child.setEntryDate(parent.getEntryDate());
        return child;
    }

    private void stubDay(LocalDate date, Todo... todos) {
        when(todoRepository.findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(USER_ID, date))
                .thenReturn(List.of(todos));
    }

    private void stubFind(Todo todo) {
        when(todoRepository.findById(todo.getId())).thenReturn(Optional.of(todo));
        when(todoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private CreateTodoRequestDTO childRequest(UUID parentId, LocalDate date) {
        CreateTodoRequestDTO dto = new CreateTodoRequestDTO();
        dto.setEntryDate(date);
        dto.setContent("Child");
        dto.setParentId(parentId);
        return dto;
    }

    @Test
    void createTodo_child_takesParentDateAndNumbersAmongSiblings() {
        Todo parent = buildTodo(UUID.randomUUID(), USER_ID, 4);
        stubFind(parent);
        stubDay(DATE, parent, buildChild(parent, 1));

        Todo result = todoService.createTodo(USER_ID, childRequest(parent.getId(), DATE.plusDays(3)));

        assertThat(result.getParentId()).isEqualTo(parent.getId());
        assertThat(result.getEntryDate()).isEqualTo(DATE);
        assertThat(result.getPosition()).isEqualTo(2);
    }

    @Test
    void createTodo_positionSkipsGapsAndIgnoresChildren() {
        Todo parent = buildTodo(UUID.randomUUID(), USER_ID, 2);
        stubDay(DATE, parent, buildChild(parent, 9));
        when(todoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(todoService.createTodo(USER_ID, childRequest(null, DATE)).getPosition()).isEqualTo(3);
    }

    @Test
    void createTodo_parentOwnedByAnotherUser_isRejected() {
        Todo parent = buildTodo(UUID.randomUUID(), UUID.randomUUID(), 0);
        stubFind(parent);

        assertThatThrownBy(() -> todoService.createTodo(USER_ID, childRequest(parent.getId(), DATE)))
                .isInstanceOf(InvalidTodoException.class);
        verify(todoRepository, never()).save(any());
    }

    @Test
    void createTodo_grandchild_isRejected() {
        Todo child = buildChild(buildTodo(UUID.randomUUID(), USER_ID, 0), 0);
        stubFind(child);

        assertThatThrownBy(() -> todoService.createTodo(USER_ID, childRequest(child.getId(), DATE)))
                .isInstanceOf(InvalidTodoException.class);
        verify(todoRepository, never()).save(any());
    }

    @Test
    void updateTodo_completingParent_completesOpenChildrenOnly() {
        Todo parent = buildTodo(UUID.randomUUID(), USER_ID, 0);
        Todo open = buildChild(parent, 0);
        Todo cancelled = buildChild(parent, 1);
        cancelled.setCancelled(true);
        stubFind(parent);
        stubDay(DATE, parent, open, cancelled);

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setCompleted(true);
        todoService.updateTodo(parent.getId(), USER_ID, dto);

        assertThat(open.isCompleted()).isTrue();
        assertThat(cancelled.isCompleted()).isFalse();
    }

    @Test
    void updateTodo_movingParent_movesChildrenAndKeepsTheirPositions() {
        LocalDate target = DATE.plusDays(1);
        Todo parent = buildTodo(UUID.randomUUID(), USER_ID, 0);
        Todo child = buildChild(parent, 3);
        Todo onTarget = buildTodo(UUID.randomUUID(), USER_ID, 5);
        stubFind(parent);
        stubDay(DATE, parent, child);
        stubDay(target, onTarget);

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setEntryDate(target);
        todoService.updateTodo(parent.getId(), USER_ID, dto);

        assertThat(parent.getEntryDate()).isEqualTo(target);
        assertThat(parent.getPosition()).isEqualTo(6);
        assertThat(child.getEntryDate()).isEqualTo(target);
        assertThat(child.getPosition()).isEqualTo(3);
    }

    @Test
    void updateTodo_movingChild_isRejected() {
        Todo child = buildChild(buildTodo(UUID.randomUUID(), USER_ID, 0), 0);
        stubFind(child);

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setEntryDate(DATE.plusDays(1));

        assertThatThrownBy(() -> todoService.updateTodo(child.getId(), USER_ID, dto))
                .isInstanceOf(InvalidTodoException.class);
        verify(todoRepository, never()).save(any());
    }

    @Test
    void reorderTodos_mixedGroups_isRejected() {
        Todo parent = buildTodo(UUID.randomUUID(), USER_ID, 0);
        Todo child = buildChild(parent, 0);
        when(todoRepository.findAllById(any())).thenReturn(List.of(parent, child));

        assertThatThrownBy(() -> todoService.reorderTodos(USER_ID, List.of(child.getId(), parent.getId())))
                .isInstanceOf(InvalidTodoException.class);
        verify(todoRepository, never()).saveAll(any());
    }

    @Test
    void getTodoSummary_childrenOfCancelledParentCountAsDone() {
        Todo parent = buildTodo(UUID.randomUUID(), USER_ID, 0);
        parent.setCancelled(true);
        when(todoRepository.findByUserIdAndEntryDateBetween(USER_ID, DATE, DATE))
                .thenReturn(List.of(parent, buildChild(parent, 0)));

        assertThat(todoService.getTodoSummary(USER_ID, DATE, DATE).get(0).isAllCompleted()).isTrue();
    }

    @Test
    void reorderTodos_siblingChildren_areRenumbered() {
        Todo parent = buildTodo(UUID.randomUUID(), USER_ID, 0);
        Todo first = buildChild(parent, 0);
        Todo second = buildChild(parent, 1);
        when(todoRepository.findAllById(any())).thenReturn(List.of(first, second));
        when(todoRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        todoService.reorderTodos(USER_ID, List.of(second.getId(), first.getId()));

        assertThat(second.getPosition()).isEqualTo(0);
        assertThat(first.getPosition()).isEqualTo(1);
    }

    @Test
    void updateTodo_cancellingOrUntickingParent_leavesChildrenAlone() {
        Todo parent = buildTodo(UUID.randomUUID(), USER_ID, 0);
        stubFind(parent);

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setCancelled(true);
        dto.setCompleted(false);
        todoService.updateTodo(parent.getId(), USER_ID, dto);

        verify(todoRepository, never()).findByUserIdAndEntryDateOrderByPositionAscCreatedAtAsc(any(), any());
        verify(todoRepository, never()).saveAll(any());
    }

    @Test
    void updateTodo_childSentItsCurrentDate_isAllowed() {
        Todo child = buildChild(buildTodo(UUID.randomUUID(), USER_ID, 0), 2);
        stubFind(child);

        UpdateTodoRequestDTO dto = new UpdateTodoRequestDTO();
        dto.setEntryDate(DATE);

        assertThat(todoService.updateTodo(child.getId(), USER_ID, dto).get().getPosition()).isEqualTo(2);
    }
}
