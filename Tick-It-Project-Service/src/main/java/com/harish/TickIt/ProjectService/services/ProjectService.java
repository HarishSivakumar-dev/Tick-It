package com.harish.TickIt.ProjectService.services;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import com.harish.TickIt.ProjectService.auth.UserPrincipal;
import com.harish.TickIt.ProjectService.dtos.AddMembersDto;
import com.harish.TickIt.ProjectService.dtos.MemberDetailsDto;
import com.harish.TickIt.ProjectService.dtos.ProjectCreationDto;
import com.harish.TickIt.ProjectService.dtos.ProjectDetDto;
import com.harish.TickIt.ProjectService.dtos.ProjectResponseDto;
import com.harish.TickIt.ProjectService.dtos.RemovalRequestDto;
import com.harish.TickIt.ProjectService.dtos.RemovalResponseDto;
import com.harish.TickIt.ProjectService.dtos.UserDetailsDto;
import com.harish.TickIt.ProjectService.dtos.UserProjectDetailsDto;
import com.harish.TickIt.ProjectService.dtos.UserProjectDto;
import com.harish.TickIt.ProjectService.enums.ProjectRole;
import com.harish.TickIt.ProjectService.enums.ProjectStatus;
import com.harish.TickIt.ProjectService.enums.RemovalRequestStatus;
import com.harish.TickIt.ProjectService.models.MemberRemovalRequests;
import com.harish.TickIt.ProjectService.models.ProjectBelongers;
import com.harish.TickIt.ProjectService.models.ProjectDetails;
import com.harish.TickIt.ProjectService.models.ProjectMembers;
import com.harish.TickIt.ProjectService.repos.MemberRemovalRequestRepo;
import com.harish.TickIt.ProjectService.repos.ProjectDetailsRepo;
import com.harish.TickIt.ProjectService.repos.ProjectMembersRepo;
import com.harish.TickIt.ProjectService.repos.ProjectMembershipRepo;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.kafka.annotation.KafkaListener;

import jakarta.transaction.Transactional;

@Component
public class ProjectService
{
	@Autowired
	private ProjectDetailsRepo pdr;
	@Autowired
	private ProjectMembersRepo pmr;
	@Autowired
	private CacheManager manager;
	@Autowired
	private ProjectMembershipRepo rep;
	@Autowired
	private MemberRemovalRequestRepo mrr;
	
	//
	@Cacheable(value="AllProjects")
	public List<ProjectResponseDto> getAllProjects()
	{
		List<ProjectResponseDto> pd= pdr.findAll().stream()
												  .map(r-> {
													  ProjectResponseDto dto= new ProjectResponseDto();
													  dto.setActive(r.isActive());
													  dto.setCreatedAt(r.getCreatedAt());
													  dto.setEndDate(r.getEndDate());
													  dto.setProjectDescription(r.getProjectDescription());
													  dto.setProjectId(r.getProjectId());
													  dto.setProjectManagerId(r.getProjectManagerId());
													  dto.setProjectName(r.getProjectName());
													  dto.setStartDate(r.getStartDate());
													  dto.setStatus(r.getStatus());
													  dto.setUpdatedAt(r.getUpdatedAt());
													  
													  return dto;
												  })
												  .toList();
		return pd;
		
	}
	
	//
	@Transactional
	@CacheEvict(value="AllProjects", allEntries=true)
	public String projectCreation(ProjectCreationDto dto)
	{
		UserPrincipal up= (UserPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
		ProjectDetails pd= new ProjectDetails();
		
		pd.setActive(true);
		pd.setCreatedAt(LocalDateTime.now());
		pd.setEndDate(null);
		pd.setProjectDescription(dto.getProjectDescription());
		pd.setProjectManagerId(up.getEmployeeId());
		pd.setProjectName(dto.getProjectName());
		pd.setStartDate(null);
		pd.setActive(Boolean.FALSE);
		pd.setStatus(ProjectStatus.NOT_STARTED);
		pd.setUpdatedAt(LocalDateTime.now());
		
		pdr.save(pd);
		
		return "Record Saved";
		
	}
	
	@Transactional
	@Caching(evict= {@CacheEvict(value="AllProjects", allEntries=true),
					 @CacheEvict(value="ProjectId", key="#dto.projectId")})
	public String projectDetailsUpdation(ProjectCreationDto dto)
	{
		ProjectDetails det= pdr.findByProjectId(dto.getProjectId()).orElseThrow(()-> new RuntimeException("No Project Id found"));
		det.setUpdatedAt(LocalDateTime.now());
		
		if(dto.getProjectDescription()!=null)
			det.setProjectDescription(dto.getProjectDescription());
		if(dto.getStatus()!=null)
		{
			det.setStatus(dto.getStatus());
			if(dto.getStatus().equals(ProjectStatus.IN_PROGRESS))
			{
				List<ProjectRole> ls= rep.findByProjectIdAndIsActiveTrue(det.getProjectId())
											.stream()
											.map(r->{
												return r.getRole();
											})
											.toList();
			
				if(!(ls.contains(ProjectRole.PROJECT_MANAGER) || ls.contains(ProjectRole.TEAM_LEAD)))
				{
					throw new RuntimeException("PROJECT CANNOT BE STARTED WITHOUT A PROJECT MANAGER OR TEAM LEAD");
				}
				det.setStartDate(LocalDate.now());
				det.setActive(Boolean.TRUE);
			}
			
			if(dto.getStatus()==ProjectStatus.CANCELLED || dto.getStatus()==ProjectStatus.COMPLETED)
			{
				List<ProjectBelongers> ls= rep.findByProjectId(det.getProjectId())
											.stream()
											.map(r->{
												r.setActive(false);
												r.setRelievedDate(LocalDateTime.now());
												return r;
											})
											.toList();
				rep.saveAll(ls);
				
				for(ProjectBelongers m : ls)
				{
					manager.getCache("UserProjects").evict(m.getEmployeeId());
				}
				
				det.setActive(Boolean.FALSE);
				det.setEndDate(LocalDate.now());
				
				manager.getCache("ProjectMembersUnassigned").clear();
				manager.getCache("ProjectMembers").evict(det.getProjectId());
			}
		}
		
		pdr.save(det);
		
		return "Updated Successfully";
		
	}
	
	@Cacheable(value="ProjectMembersUnassigned")
	public List<UserDetailsDto> getAllEmployeesUnassigned()
	{
		List<UserDetailsDto> res= pmr.findAll().stream()
											   .map(r->{
															UserDetailsDto dto= new UserDetailsDto();
															dto.setMailId(r.getMailId());
															dto.setEmployeeId(r.getEmployeeId());
															dto.setUserName(r.getUserName());
																 
															return dto;
														})
											   .toList();
		
		return res;
	}
	
	@KafkaListener(topics="project-member-topic", groupId="member-info")
	@CacheEvict(value="ProjectMembersUnassigned", allEntries=true)
	public String userInfoPopulation(UserProjectDto dto)
	{
		ProjectMembers pm= new ProjectMembers();
		pm.setEmployeeId(dto.getEmployeeId());
		pm.setUserName(dto.getUserName());
		pm.setMailId(dto.getEmail());
		
		pmr.save(pm);
		
		return "Saved";
	}
	
	@Cacheable(value="UserProjects", key="#employeeId")
	public List<UserProjectDetailsDto> getAllUserProjects(long employeeId)
	{
		List<ProjectBelongers> proj= rep.findByEmployeeId(employeeId);
								
		
		if(proj.isEmpty())
		{
			List<UserProjectDetailsDto> dt= null;
			return dt;
		}
		else
		{
			List<UserProjectDetailsDto> res= proj.stream()
					 .map(r->{
						 UserProjectDetailsDto dto= new UserProjectDetailsDto();
						 dto.setAssignedDate(r.getAssignedDate());
						 dto.setMailId(r.getMailId());
						 dto.setProjectId(r.getProjectId());
						 dto.setRelievedDate(r.getRelievedDate());
						 dto.setRole(r.getRole());
						 dto.setEmployeeId(r.getEmployeeId());
						 dto.setUserName(r.getUserName());
						 
						 return dto;
					 })
					 .toList();
			return res;
		}
	}
	
	@Transactional
	@Caching(evict= {	@CacheEvict(value="ProjectMembersUnassigned", allEntries=true),
						@CacheEvict(value="UserProjects", allEntries=true),
						@CacheEvict(value="ProjectMembers", key="#projectId")})
	public String addMembersIntoProject(List<AddMembersDto> dto, Long projectId)
	{
		List<String> roles= SecurityContextHolder.getContext().getAuthentication().getAuthorities()
																				  .stream()
																				  .map(r->{
																					  String s= r.getAuthority();
																					  return s;
																				  })
																				  .toList();
		
		UserPrincipal up= (UserPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
		boolean res = rep.existsByProjectIdAndEmployeeIdAndRole(projectId, up.getEmployeeId(), ProjectRole.PROJECT_MANAGER);
		boolean rl= roles.contains("ROLE_ADMIN") || roles.contains("ROLE_MANAGER");
		
		if(!rl && !res)
		{
			throw new RuntimeException("ACCESS DENIED");
		}
		
		List<Long> ls= dto.stream()
						  .map(r->{
								return r.getEmployeeId();
						   })
						  .toList();
		
		List<ProjectMembers> bel= pmr.findByEmployeeIdIn(ls);
		
		if(bel.size()!=dto.size())
		{
			throw new RuntimeException("SOME EMPLOYEES NOT FOUND");
		}
		
		List<ProjectBelongers> bl= new ArrayList<ProjectBelongers>();
		for(AddMembersDto dt : dto)
		{
			ProjectBelongers b= new ProjectBelongers();
			b.setActive(true);
			b.setAssignedDate(LocalDateTime.now());
			b.setEmployeeId(dt.getEmployeeId());
			b.setProjectId(projectId);
			b.setRole(dt.getRole());
			b.setUserName(dt.getUserName());
			b.setMailId(dt.getMailId());
			
			bl.add(b);
			
			manager.getCache("UserProjects").evict(dt.getEmployeeId());
			manager.getCache("ProjectMembers").evict(projectId);
		}
		
		rep.saveAll(bl);
		
		return "Saved all Details";
	}
	
	@Cacheable(value="ProjectMembers", key="#projectId")
	public List<UserProjectDetailsDto> getProjectMembers(Long projectId)
	{
		List<UserProjectDetailsDto> ls= rep.findByProjectId(projectId)
				                           .stream()
				                           .map(r->
				                           {
				                        	   UserProjectDetailsDto dt= new UserProjectDetailsDto();
				                        	   dt.setAssignedDate(r.getAssignedDate());
				                        	   dt.setMailId(r.getMailId());
				                        	   dt.setProjectId(r.getProjectId());
				                        	   dt.setRelievedDate(r.getRelievedDate());
				                        	   dt.setRole(r.getRole());
				                        	   dt.setEmployeeId(r.getEmployeeId());
				                        	   dt.setUserName(r.getUserName());
				                        	   
				                        	   return dt;
				                           })
				                           .toList();
		return ls;
		
	}

	@Cacheable(value="ProjectId", key="#projectId")
	public ProjectDetDto findProject(long projectId) 
	{
		Optional<ProjectDetails> pm= pdr.findByProjectId(projectId);
		
		if(pm.isEmpty())
		{
			throw new RuntimeException("NO PROJECT FOUND !");
		}
		else
		{
			ProjectDetails pd= pm.get();
			
			ProjectDetDto pdt= new ProjectDetDto();
			pdt.setActive(pd.isActive());
			pdt.setProjectId(pd.getProjectId());
			pdt.setProjectName(pd.getProjectName());
			
			return pdt;
		}	
	}
	
	@Transactional
	public String removeMemberFromProject(RemovalResponseDto dto)
	{
		long projectId=dto.getProjectId();
		long employeeId=dto.getEmployeeId();
		
		UserPrincipal up= (UserPrincipal)SecurityContextHolder.getContext().getAuthentication().getPrincipal();
		ProjectBelongers bel= rep.findByProjectIdAndEmployeeId(projectId, employeeId);
		
		if(bel==null)
			throw new RuntimeException("NO RECORD FOUND");
		else
		{
			int count1= rep.countByProjectIdAndRole(projectId, ProjectRole.PROJECT_MANAGER);
			int count2= rep.countByProjectIdAndRole(projectId, ProjectRole.TEAM_LEAD);
			
			if((bel.getRole().equals(ProjectRole.PROJECT_MANAGER) && count1==1) || (bel.getRole().equals(ProjectRole.TEAM_LEAD) && count2==1))
			{
				if(!dto.getStatus().equals(RemovalRequestStatus.REJECTED))
				throw new RuntimeException("THIS ACTION CANNOT BE PERFORMED AS THIS IS THE ONLY "+bel.getRole()+" IN THE PROJECT");
			}
			
			if(dto.getStatus().equals(RemovalRequestStatus.APPROVED))
			{
				bel.setActive(false);
				bel.setRelievedDate(LocalDateTime.now());
			}
	
			MemberRemovalRequests mrq= mrr.findByEmployeeIdAndProjectId(employeeId, projectId);
			mrq.setHandledById(up.getEmployeeId());
			mrq.setHandledDate(LocalDateTime.now());
			mrq.setStatus(dto.getStatus());
			
			manager.getCache("UserProjects").evict(employeeId);
			manager.getCache("ProjectMembers").evict(projectId);
			
			if(dto.getStatus().equals(RemovalRequestStatus.APPROVED))
			return "Member Removed Successfully";
			else
			return "Member Removal Rejected";
		}
	}
	
	public String submitRemovalRequest(RemovalRequestDto dto)
	{
		UserPrincipal up= (UserPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
		ProjectBelongers bel= rep.findByProjectIdAndEmployeeId(dto.getProjectId(), up.getEmployeeId());
		
		if(bel==null)
		{
			throw new RuntimeException("NO RECORD FOUND ! ");
		}
		else
		{
			if(!bel.getRole().equals(ProjectRole.PROJECT_MANAGER))
			{
				throw new RuntimeException("CANNOT SUBMIT REQUEST");
			}
			else
			{
				MemberRemovalRequests req= new MemberRemovalRequests();
				req.setEmployeeId(dto.getEmployeeId());
				req.setProjectId(bel.getProjectId());
				req.setReason(dto.getReason());
				req.setRequestedDate(LocalDateTime.now());
				req.setRequestedManagerId(up.getEmployeeId());
				req.setStatus(com.harish.TickIt.ProjectService.enums.RemovalRequestStatus.PENDING);
				req.setHandledById(null);
				req.setHandledDate(null);
				
				mrr.save(req);
				
				return "Request Submitted Successfully";
			}
		}	
	}
	
	public List<RemovalResponseDto> getAllRemovalRequests()
	{
		List<RemovalResponseDto> ls= mrr.findByStatus(com.harish.TickIt.ProjectService.enums.RemovalRequestStatus.PENDING)
											.stream()
											.map(r->{
												RemovalResponseDto dto= new RemovalResponseDto();
												dto.setEmployeeId(r.getEmployeeId());
												dto.setHandledById(r.getHandledById());
												dto.setHandledDate(r.getHandledDate());
												dto.setProjectId(r.getProjectId());
												dto.setReason(r.getReason());
												dto.setRequestedDate(r.getRequestedDate());
												dto.setRequestedManagerId(r.getRequestedManagerId());
												dto.setStatus(r.getStatus());
												
												return dto;
											})
											.toList();
											
		
		return ls;
	}
	
	public List<RemovalResponseDto> getAllRemovalRequestsByManagerId(RemovalRequestStatus status)
	{
		
		UserPrincipal up= (UserPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
		List<MemberRemovalRequests> lk= new ArrayList<>();
		
		if(status==null)
		{
			lk=mrr.findByRequestedManagerId(up.getEmployeeId());
		}
		else
		{
			lk=mrr.findByRequestedManagerIdAndStatus(up.getEmployeeId(),status);
		}
		
			List<RemovalResponseDto> ls= lk.stream()
										   .map(r->{
											   		RemovalResponseDto dto= new RemovalResponseDto();
											   		dto.setEmployeeId(r.getEmployeeId());
											   		dto.setHandledById(r.getHandledById());
											   		dto.setHandledDate(r.getHandledDate());
											   		dto.setProjectId(r.getProjectId());
											   		dto.setReason(r.getReason());
											   		dto.setRequestedDate(r.getRequestedDate());
											   		dto.setRequestedManagerId(r.getRequestedManagerId());
											   		dto.setStatus(r.getStatus());
						
											   		return dto;
										   		   })
										   .toList();
			return ls;
	}
	
	public MemberDetailsDto verifyEmployeeProjectId(long projectId)
	{
		UserPrincipal usr= (UserPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
		ProjectBelongers pm= rep.findByProjectIdAndEmployeeIdAndIsActiveTrue(projectId, usr.getEmployeeId());
		
		if(pm==null)
		{
			throw new RuntimeException("UNAUTHORIZED");
		}
		MemberDetailsDto dto= new MemberDetailsDto();
		dto.setEmployeeId(pm.getEmployeeId());
		dto.setMailId(pm.getMailId());
		dto.setProjectId(pm.getProjectId());
		dto.setRole(pm.getRole());
		dto.setUserName(pm.getUserName());
		dto.setAssignedDate(pm.getAssignedDate());
		dto.setRelievedDate(pm.getRelievedDate());
		dto.setIsProjectActive(pm.isActive());
		
		return dto;
	}

	public MemberDetailsDto verifyEmployeeProjectId(long projectId, long employeeId)
	{	
		ProjectBelongers pm= rep.findByProjectIdAndEmployeeIdAndIsActiveTrue(projectId, employeeId);
		
		if(pm==null)
		{
			throw new RuntimeException("UNAUTHORIZED");
		}
		MemberDetailsDto dto= new MemberDetailsDto();
		dto.setEmployeeId(pm.getEmployeeId());
		dto.setMailId(pm.getMailId());
		dto.setProjectId(pm.getProjectId());
		dto.setRole(pm.getRole());
		dto.setUserName(pm.getUserName());
		dto.setAssignedDate(pm.getAssignedDate());
		dto.setRelievedDate(pm.getRelievedDate());
		dto.setIsProjectActive(pm.isActive());
		
		return dto;
	}
}
