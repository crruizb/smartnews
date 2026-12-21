package com.github.cristianrb.smartnews.repository;

import com.github.cristianrb.smartnews.entity.UserDAO;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface UsersRepository extends JpaRepository<UserDAO, String> {

    @Modifying
    @Query(value = "INSERT INTO users (id) VALUES (:id) ON CONFLICT DO NOTHING", nativeQuery = true)
    void ensureUser(@Param("id") String id);

    @Query(value = "SELECT id FROM users WHERE id = :id FOR UPDATE", nativeQuery = true)
    String lockUser(@Param("id") String id);

    /** Called inside the same transaction as the vote or snapshot replacement. */
    default void ensureAndLock(String id) {
        ensureUser(id);
        lockUser(id);
    }
}
