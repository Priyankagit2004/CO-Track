package com.cummins.cotrack.service;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.model.*;
import com.cummins.cotrack.repo.Repositories.*;
import com.cummins.cotrack.web.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MappingConcurrencyTest {
    private final MappingRepository mappings = mock(MappingRepository.class);
    private final CourseOutcomeRepository outcomes = mock(CourseOutcomeRepository.class);
    private final ProgramOutcomeRepository pos = mock(ProgramOutcomeRepository.class);
    private final MappingService service = new MappingService(mock(CourseService.class), outcomes, pos, mappings, mock(SuggestionEngine.class));
    private final CourseOutcome co = new CourseOutcome();
    private final ProgramOutcome po = new ProgramOutcome();
    private final CoPoMapping cell = new CoPoMapping();

    @BeforeEach void fixture() {
        co.setId(11L);
        po.setId(21L);
        po.setCode("PO1");
        cell.setId(31L);
        cell.setVersion(3L);
        cell.setStrength(2);
        cell.setOutcome(co);
        cell.setPo(po);
        cell.setJustification("Already saved");
        when(outcomes.findById(11L)).thenReturn(Optional.of(co));
        when(pos.findByCode("PO1")).thenReturn(Optional.of(po));
        when(mappings.findByOutcomeIdAndPoId(11L, 21L)).thenReturn(Optional.of(cell));
        when(mappings.findById(31L)).thenReturn(Optional.of(cell));
    }

    private void conflict(org.junit.jupiter.api.function.Executable action) {
        assertEquals(409, assertThrows(ApiException.class, action).getStatus().value());
    }

    @Test void staleEditCannotChangeExistingMapping() {
        conflict(() -> service.update(new MappingUpdateRequest(11L, "PO1", 3, "old editor", 31L, 2L)));
        conflict(() -> service.update(new MappingUpdateRequest(11L, "PO1", 3, "old replaced row", 30L, 3L)));
        conflict(() -> service.update(new MappingUpdateRequest(11L, "PO1", 3, "racing insert", null, null)));
        assertEquals("Already saved", cell.getJustification());
        verify(mappings, never()).saveAndFlush(any());
    }

    @Test void matchingRevisionReturnsNewVersion() {
        when(mappings.saveAndFlush(cell)).thenAnswer(invocation -> {
            cell.setVersion(cell.getVersion() + 1);
            return cell;
        });
        MappingCellDto actual = service.update(new MappingUpdateRequest(11L, "PO1", 3, "saved draft", 31L, 3L));
        assertEquals(4L, actual.version());
        assertEquals("saved draft", actual.justification());
    }

    @Test void anActualWriteConflictAlsoReturns409() {
        when(mappings.saveAndFlush(cell)).thenThrow(new OptimisticLockingFailureException("concurrent write"));
        conflict(() -> service.update(new MappingUpdateRequest(11L, "PO1", 3, "racing edit", 31L, 3L)));
    }

    @Test void approveAndDeclineCheckTheRevision() {
        conflict(() -> service.approve(31L, 2L, "chair@example.test"));
        conflict(() -> service.declineSuggestion(new MappingActionRequest(31L, null, null, null, null, 2L)));
        assertEquals(MappingStatus.SUGGESTED, cell.getStatus());
        verify(mappings, never()).delete(cell);
    }

    @Test void bulkApprovalRequiresTheExactPendingSnapshot() {
        when(mappings.findAllForCourse(1L)).thenReturn(List.of(cell));
        conflict(() -> service.approveAll(1L, new MappingBulkApprovalRequest(List.of()), "chair@example.test"));
        conflict(() -> service.approveAll(1L, new MappingBulkApprovalRequest(List.of(new MappingRevision(31L, 2L))), "chair@example.test"));
        assertEquals(1, service.approveAll(1L, new MappingBulkApprovalRequest(List.of(new MappingRevision(31L, 3L))), "chair@example.test"));
        assertEquals(MappingStatus.APPROVED, cell.getStatus());
    }
}
