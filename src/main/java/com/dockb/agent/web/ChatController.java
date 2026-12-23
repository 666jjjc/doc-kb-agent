package com.dockb.agent.web;

import com.dockb.agent.dto.ChatTurnResponse;
import com.dockb.agent.dto.SessionView;
import com.dockb.agent.service.ChatService;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sessions")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping
    public SessionView create() {
        return chatService.createSession();
    }

    @GetMapping("/{id}")
    public SessionView get(@PathVariable String id) {
        return chatService.getSession(id);
    }

    @PostMapping("/{id}/messages")
    public ChatTurnResponse ask(@PathVariable String id, @RequestBody AskRequest request) {
        return chatService.ask(id, request.content());
    }

    public record AskRequest(@NotBlank String content) {
    }
}
