package org.jahia.community.sessionmanager.core;

import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.usermanager.JahiaUser;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Runs a task while the thread has no current user, then gives the user back to the thread.
 * <p>
 * Jahia publishes a user node after each change of it in the default workspace. That publication
 * is the work of the current user of the thread, whatever the JCR session of the change. Jahia then
 * checks the rights of that user on the user node, and an administrator who has only the permission
 * of the module has none: Jahia writes an error in its log, and the publication stays incomplete.
 * Without a current user, the publication is the work of the system, as the change is.
 *
 * @param <U> the type of the user of the thread
 */
final class SystemWork<U> {

    private final Supplier<U> currentUser;
    private final Consumer<U> currentUserSetter;

    /**
     * @param currentUser       reads the current user of the thread, {@code null} when it has none
     * @param currentUserSetter sets the current user of the thread, {@code null} for none
     */
    SystemWork(Supplier<U> currentUser, Consumer<U> currentUserSetter) {
        this.currentUser = currentUser;
        this.currentUserSetter = currentUserSetter;
    }

    /** The current user of the thread, as the JCR session factory of Jahia holds it. */
    static SystemWork<JahiaUser> ofJahia() {
        return new SystemWork<>(() -> JCRSessionFactory.getInstance().getCurrentUser(),
                user -> JCRSessionFactory.getInstance().setCurrentUser(user));
    }

    /**
     * @return the result of the task. The thread has its user again after the task, also when the
     *         task fails.
     */
    <T> T call(Supplier<T> task) {
        U user = currentUser.get();
        currentUserSetter.accept(null);
        try {
            return task.get();
        } finally {
            currentUserSetter.accept(user);
        }
    }
}
