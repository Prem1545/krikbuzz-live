package com.krikbuzz.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.krikbuzz.backend.entity.UserToken;

public interface UserTokenRepository extends JpaRepository<UserToken, Long> {

    @Query("SELECT ut FROM UserToken ut JOIN FETCH ut.user WHERE ut.tokenHash = :tokenHash")
    Optional<UserToken> findByTokenHashWithUser(@Param("tokenHash") String tokenHash);
}
