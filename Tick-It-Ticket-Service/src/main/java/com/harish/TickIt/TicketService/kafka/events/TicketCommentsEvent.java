package com.harish.TickIt.TicketService.kafka.events;

import com.harish.TickIt.TicketService.dtos.TicketCommentPayloadDto;

public class TicketCommentsEvent
{
	private String message; 
	private TicketCommentPayloadDto details;
	
	
	public TicketCommentsEvent(String message, TicketCommentPayloadDto details) {
		super();
		this.message = message;
		this.details = details;
	}
	public String getMessage() {
		return message;
	}
	public void setMessage(String message) {
		this.message = message;
	}
	public TicketCommentPayloadDto getDetails() {
		return details;
	}
	public void setDetails(TicketCommentPayloadDto details) {
		this.details = details;
	}
	
	
	
}
