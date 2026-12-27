package com.harish.TickIt.ProjectService.controllers;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.harish.TickIt.ProjectService.auth.UserPrincipal;
import com.harish.TickIt.ProjectService.dtos.MemberDetailsDto;
import com.harish.TickIt.ProjectService.dtos.UserDetailsDto;
import com.harish.TickIt.ProjectService.dtos.UserProjectDetailsDto;
import com.harish.TickIt.ProjectService.dtos.UserProjectDto;
import com.harish.TickIt.ProjectService.enums.RemovalRequestStatus;
import com.harish.TickIt.ProjectService.services.ProjectService;

@RestController
@RequestMapping("/app")
public class ProjectMemberController
{
	@Autowired
	private ProjectService ps;
	
	@GetMapping("/projects/get/members")
	@PreAuthorize("hasAnyRole('MANAGER', 'ADMIN')")
	public ResponseEntity<List<UserDetailsDto>> getAllAvailableMembers()
	{
		return ResponseEntity.status(HttpStatus.OK).body(ps.getAllEmployeesUnassigned());
	}
	
	@PostMapping("/projects/add/default")
	public ResponseEntity<String> addDefaultUserDataPostRegistration(@RequestBody UserProjectDto dto)
	{
		return ResponseEntity.status(HttpStatus.CREATED).body(ps.userInfoPopulation(dto));
	}
	
	@GetMapping("/projects/myProjects/get")
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<List<UserProjectDetailsDto>> getProjectsForUser()
	{
		UserPrincipal up= (UserPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
		return ResponseEntity.status(HttpStatus.OK).body(ps.getAllUserProjects(up.getEmployeeId()));
	}
	
	@GetMapping("/projects/get/{projectId}")
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<MemberDetailsDto> verifyEmployeeProjectId(@PathVariable long projectId)
	{
		return ResponseEntity.status(HttpStatus.OK).body(ps.verifyEmployeeProjectId(projectId));
	}
	
	@GetMapping("/projects/get/{projectId}/{employeeId}")
	@PreAuthorize("hasRole('USER')")
	public ResponseEntity<MemberDetailsDto> verifyEmployeeProjectId(@PathVariable long projectId, @PathVariable long employeeId)
	{
		return ResponseEntity.status(HttpStatus.OK).body(ps.verifyEmployeeProjectId(projectId, employeeId));
	}
	
	@PostMapping("/projects/handle/member/removal")
	@PreAuthorize("hasAnyRole('MANAGER', 'ADMIN')")
	public ResponseEntity<String> handleMemberRemovalRequest(@RequestBody com.harish.TickIt.ProjectService.dtos.RemovalResponseDto dto)
	{
		return ResponseEntity.status(HttpStatus.OK).body(ps.removeMemberFromProject(dto));
	}
	
	@GetMapping("/projects/get/member/removal/requests")
	@PreAuthorize("hasAnyRole('USER')")
	public ResponseEntity<List<com.harish.TickIt.ProjectService.dtos.RemovalResponseDto>> getMemberRemovalRequests(@RequestParam(required=false) RemovalRequestStatus status)
	{
		return ResponseEntity.status(HttpStatus.OK).body(ps.getAllRemovalRequestsByManagerId(status));
	}
	
	@GetMapping("/projects/get/removal")
	@PreAuthorize("hasAnyRole('MANAGER', 'ADMIN')")
	public ResponseEntity<List<com.harish.TickIt.ProjectService.dtos.RemovalResponseDto>> getAllMemberRemovalRequests()
	{
		return ResponseEntity.status(HttpStatus.OK).body(ps.getAllRemovalRequests());
	}
	
	@PostMapping("/projects/member/removal/submit")
	@PreAuthorize("hasAnyRole('USER')")
	public ResponseEntity<String> requestMemberRemoval(@RequestBody com.harish.TickIt.ProjectService.dtos.RemovalRequestDto dto)
	{
		return ResponseEntity.status(HttpStatus.OK).body(ps.submitRemovalRequest(dto));
	}
}
