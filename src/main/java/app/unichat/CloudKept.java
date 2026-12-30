package app.unichat;

import app.unichat.cloud.CloudInputs;
import app.unichat.service.ChatService;

import java.util.List;

/** What else the person keeps that the cloud carries merged ({@link CloudInputs.Kept}), from each of its owners. */
final class CloudKept {
    private CloudKept() {}

    static CloudInputs.Kept of(ChatService svc) {
        return new CloudInputs.Kept(List.of(), List.of(), null);
    }
}
