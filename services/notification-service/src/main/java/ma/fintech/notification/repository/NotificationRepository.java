package ma.fintech.notification.repository;

import java.util.UUID;

import ma.fintech.notification.domain.Notification;
import ma.fintech.notification.domain.NotificationType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    /** {@code unreadOnly=false} and {@code type=null} mean "no filter" (GET /api/v1/notifications). */
    @Query("""
            SELECT n FROM Notification n
            WHERE (:unreadOnly = false OR n.read = false)
              AND (:type IS NULL OR n.type = :type)
            """)
    Page<Notification> search(@Param("unreadOnly") boolean unreadOnly,
                              @Param("type") NotificationType type,
                              Pageable pageable);
}
