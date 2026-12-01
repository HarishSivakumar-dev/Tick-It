package com.harish.TickIt.ProjectService.dtos;

import java.time.LocalDateTime;

import com.harish.TickIt.ProjectService.enums.RemovalRequestStatus;

public class RemovalResponseDto
{
	private long projectId;
	private long employeeId;
	private String reason;
	private LocalDateTime requestedDate;
	private long requestedManagerId;
	private Long handledById;
	private LocalDateTime handledDate;
	private RemovalRequestStatus status;
	
	
	public long getProjectId() {
		return projectId;
	}
	public void setProjectId(long projectId) {
		this.projectId = projectId;
	}
	public long getEmployeeId() {
		return employeeId;
	}
	public void setEmployeeId(long employeeId) {
		this.employeeId = employeeId;
	}
	public String getReason() {
		return reason;
	}
	public void setReason(String reason) {
		this.reason = reason;
	}
	public LocalDateTime getRequestedDate() {
		return requestedDate;
	}
	public void setRequestedDate(LocalDateTime requestedDate) {
		this.requestedDate = requestedDate;
	}
	public long getRequestedManagerId() {
		return requestedManagerId;
	}
	public void setRequestedManagerId(long requestedManagerId) {
		this.requestedManagerId = requestedManagerId;
	}
	public Long getHandledById() {
		return handledById;
	}
	public void setHandledById(Long handledById) {
		this.handledById = handledById;
	}
	public LocalDateTime getHandledDate() {
		return handledDate;
	}
	public void setHandledDate(LocalDateTime handledDate) {
		this.handledDate = handledDate;
	}
	public RemovalRequestStatus getStatus() {
		return status;
	}
	public void setStatus(RemovalRequestStatus status) {
		this.status = status;
	}
	
}
