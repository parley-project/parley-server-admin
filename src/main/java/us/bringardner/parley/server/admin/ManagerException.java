package us.bringardner.parley.server.admin;

/** The process that runs the servers can't be used right now: the person must sign in (401) or it can't be reached (503). */
public class ManagerException extends RuntimeException {

	private static final long serialVersionUID = 1L;
	private final int status;

	public ManagerException(int status, String message) {
		super(message);
		this.status = status;
	}

	/** @return the HTTP status that tells it: 401 to sign in, 503 when the process can't be reached */
	public int getStatus() {
		return status;
	}
}
