package com.harish.TickIt.ProjectService.repos;

import java.util.List;
import com.harish.TickIt.ProjectService.enums.RemovalRequestStatus;
import com.harish.TickIt.ProjectService.models.MemberRemovalRequests;

public interface MemberRemovalRequestRepo extends org.springframework.data.jpa.repository.JpaRepository<com.harish.TickIt.ProjectService.models.MemberRemovalRequests, Long>
{
	List<com.harish.TickIt.ProjectService.models.MemberRemovalRequests> findByStatus(com.harish.TickIt.ProjectService.enums.RemovalRequestStatus status);
	List<com.harish.TickIt.ProjectService.models.MemberRemovalRequests> findByRequestedManagerIdAndStatus(Long employeeId, RemovalRequestStatus status);
	MemberRemovalRequests findByEmployeeIdAndProjectId(long employeeId, long projectId);
	List<com.harish.TickIt.ProjectService.models.MemberRemovalRequests> findByRequestedManagerId(Long employeeId);
}
