package com.dockb.agent.agent;

import com.dockb.agent.config.AppProperties;
import com.dockb.agent.domain.ChatMessage;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AgentOrchestrator {

    private final AppProperties properties;
    private final DemoAgent demoAgent;
    private final LiveAgent liveAgent;

    public AgentOrchestrator(AppProperties properties, DemoAgent demoAgent, LiveAgent liveAgent) {
        this.properties = properties;
        this.demoAgent = demoAgent;
        this.liveAgent = liveAgent;
    }

    public boolean demoMode() {
        return properties.getLlm().useDemoMode();
    }

    public AgentTurn answer(String question, List<ChatMessage> history) {
        if (demoMode()) {
            return demoAgent.answer(question, history);
        }
        return liveAgent.answer(question, history);
    }
}
