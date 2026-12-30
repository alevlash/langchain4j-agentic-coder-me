package dev.dima.agenticcoder;

record RequestCommand(String request, boolean allowEdits, OrchestrationMode orchestrationMode) {

    static RequestCommand parse(String input) {
        String request = input.trim();
        boolean allowEdits = false;
        boolean authorizationSelected = false;
        OrchestrationMode orchestrationMode = OrchestrationMode.SUPERVISOR;
        boolean orchestrationSelected = false;

        while (true) {
            if (request.equals("/edit") || request.equals("/ask")) {
                throw new IllegalArgumentException("Usage: /edit <request> or /ask <request>");
            }
            if (request.equals("/workflow") || request.equals("/supervisor")) {
                throw new IllegalArgumentException("Usage: /workflow <request> or /supervisor <request>");
            }
            if (request.startsWith("/edit ")) {
                if (authorizationSelected) {
                    throw new IllegalArgumentException("Use only one of /edit or /ask.");
                }
                authorizationSelected = true;
                allowEdits = true;
                request = request.substring("/edit ".length()).trim();
            } else if (request.startsWith("/ask ")) {
                if (authorizationSelected) {
                    throw new IllegalArgumentException("Use only one of /edit or /ask.");
                }
                authorizationSelected = true;
                request = request.substring("/ask ".length()).trim();
            } else if (request.startsWith("/workflow ")) {
                if (orchestrationSelected) {
                    throw new IllegalArgumentException("Use only one of /workflow or /supervisor.");
                }
                orchestrationSelected = true;
                orchestrationMode = OrchestrationMode.WORKFLOW;
                request = request.substring("/workflow ".length()).trim();
            } else if (request.startsWith("/supervisor ")) {
                if (orchestrationSelected) {
                    throw new IllegalArgumentException("Use only one of /workflow or /supervisor.");
                }
                orchestrationSelected = true;
                request = request.substring("/supervisor ".length()).trim();
            } else {
                break;
            }
        }

        if (request.isEmpty()) {
            throw new IllegalArgumentException("A request must follow the command.");
        }
        return new RequestCommand(request, allowEdits, orchestrationMode);
    }
}
