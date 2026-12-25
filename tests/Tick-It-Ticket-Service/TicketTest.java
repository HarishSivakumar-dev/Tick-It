package com.harish.TickIt.TicketService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import com.harish.TickIt.TicketService.auth.UserPrincipal;
import com.harish.TickIt.TicketService.dtos.MemberDetailsDto;
import com.harish.TickIt.TicketService.dtos.TicketCommentDto;
import com.harish.TickIt.TicketService.dtos.TicketDetailsDto;
import com.harish.TickIt.TicketService.dtos.TicketResponseDto;
import com.harish.TickIt.TicketService.feign.ProjectFeignClient;
import com.harish.TickIt.TicketService.kafka.events.TicketActionEvent;
import com.harish.TickIt.TicketService.kafka.events.TicketCommentsEvent;
import com.harish.TickIt.TicketService.model.Ticket;
import com.harish.TickIt.TicketService.model.TicketComments;
import com.harish.TickIt.TicketService.repos.TicketCommentsRepo;
import com.harish.TickIt.TicketService.repos.TicketRepo;
import com.harish.TickIt.TicketService.services.TicketActionService;
import com.harish.TickIt.TicketService.services.TicketCommentService;
import com.harish.TickIt.TicketService.wrapperimpl.TicketWrapperImpl;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class TicketTest {

    @BeforeEach
    void signIn() {
        UserPrincipal user = new UserPrincipal();
        user.setEmployeeId(42L);
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Mock TicketRepo tickets;
    @Mock TicketCommentsRepo comments;
    @Mock ProjectFeignClient projects;
    @Mock TicketWrapperImpl wrapper;
    @Mock KafkaTemplate<String, Object> kafka;
    @Mock RedisTemplate<String, List<TicketResponseDto>> cache;
    @InjectMocks TicketActionService actions;
    @InjectMocks TicketCommentService discussion;
    MemberDetailsDto member = new MemberDetailsDto();
    Ticket ticket = new Ticket();

    @BeforeEach
    void prepare() {
        ticket.setProjectId(7L);
        member.setRole("TEAM_LEAD");
        member.setIsProjectActive(true);
    }

    @Test
    void projectMembershipSurvivesJsonRoundTrip() {
        var source = new com.harish.TickIt.ProjectService.dtos.MemberDetailsDto();
        source.setActive(true);
        source.setRole(com.harish.TickIt.ProjectService.enums.ProjectRole.TEAM_LEAD);
        var mapper = JsonMapper.builder().build();
        String json = mapper.writeValueAsString(source);
        var received = mapper.readValue(json, MemberDetailsDto.class);
        assertEquals("TEAM_LEAD", received.getRole());
        when(projects.verifyEmployee(7L)).thenReturn(ResponseEntity.ok(received));
        assertTrue(actions.verifyEmployeeProjectId(7L, Set.of("TEAM_LEAD")), json);
    }

    @Test
    void roleAndActiveStatusAreRequired() {
        when(projects.verifyEmployee(7L)).thenReturn(ResponseEntity.ok(member));
        assertTrue(actions.verifyEmployeeProjectId(7L, Set.of("TEAM_LEAD")));
        assertFalse(actions.verifyEmployeeProjectId(7L, Set.of("PROJECT_MANAGER")));
        member.setIsProjectActive(false);
        assertFalse(actions.verifyEmployeeProjectId(7L, Set.of("TEAM_LEAD")));
    }

    @Test
    void missingMembershipDeniesAccessBeforeCacheLookup() {
        when(projects.verifyEmployee(7L)).thenReturn(ResponseEntity.noContent().build());
        assertEquals("UNAUTHORIZED", assertThrows(RuntimeException.class,
            () -> actions.getProjectTickets(7)).getMessage());
        verifyNoInteractions(cache, tickets);
    }

    @Test
    void creationPersistsInvalidatesAndPublishes() {
        var dto = new TicketDetailsDto();
        dto.setProjectId(7L);
        var event = new TicketActionEvent("CREATED", null);
        when(wrapper.createTicket(dto)).thenReturn(ticket);
        when(wrapper.TicketEvent("CREATED", ticket)).thenReturn(event);
        actions.createTicket(dto);
        verify(tickets).save(ticket);
        for (String key : List.of("projectTickets:7", "AvailableTickets:7", "AllTickets:7")) {
            verify(cache).delete(key);
        }
        verify(kafka).send("Ticket-Events", "ProjectId:7", event);
    }

    @Test
    void missingTicketStopsComment() {
        assertEquals("TICKET NOT FOUND", assertThrows(RuntimeException.class,
            () -> discussion.createComment(1, new TicketCommentDto())).getMessage());
        verifyNoInteractions(comments, kafka);
    }

    @Test
    void cannotReplyAcrossTickets() {
        when(tickets.findById(1)).thenReturn(Optional.of(ticket));
        when(projects.verifyEmployee(7L)).thenReturn(ResponseEntity.ok(member));
        var parent = new TicketComments();
        parent.setTicketId(2);
        when(comments.findById(3)).thenReturn(Optional.of(parent));
        var dto = new TicketCommentDto();
        dto.setParentCommentId(3);
        assertEquals("NO TICKET FOUND", assertThrows(RuntimeException.class,
            () -> discussion.createComment(1, dto)).getMessage());
        verify(comments, never()).save(any());
        verifyNoInteractions(kafka);
    }

    @Test
    void newCommentRetainsProjectForFutureEvents() {
        when(tickets.findById(1)).thenReturn(Optional.of(ticket));
        when(projects.verifyEmployee(7L)).thenReturn(ResponseEntity.ok(member));
        var dto = new TicketCommentDto();
        dto.setMessage("Ready");
        discussion.createComment(1, dto);
        verify(kafka).send(eq("Ticket-Comments"), eq("ProjectId:7"), any(TicketCommentsEvent.class));
        var saved = ArgumentCaptor.forClass(TicketComments.class);
        verify(comments).save(saved.capture());
        assertEquals(42L, saved.getValue().getEmployeeId());
        assertEquals(7L, saved.getValue().getProjectId());
    }

    @Test
    void onlyOwnerCanEditOrDelete() {
        var comment = new TicketComments();
        comment.setEmployeeId(99L);
        comment.setDeleted(false);
        when(comments.findById(3)).thenReturn(Optional.of(comment));
        assertThrows(RuntimeException.class, () -> discussion.updateComment(3, "Changed"));
        assertThrows(RuntimeException.class, () -> discussion.softDeleteEmployeeComment(3));
        assertFalse(comment.getDeleted());
        verifyNoInteractions(kafka);
    }
}
