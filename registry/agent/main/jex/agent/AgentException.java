package jex.agent;

/** The agent couldn't finish: Claude declined, ran out of room, or took too many turns. */
public class AgentException extends RuntimeException {

    public AgentException(String message) {
        super(message);
    }
}
