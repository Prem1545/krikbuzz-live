
package com.krikbuzz.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.krikbuzz.backend.entity.User;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByGuestToken(String guestToken);

    Optional<User> findByUsername(String username);

    Optional<User> findByEmail(String email);

    Optional<User> findByAuthTokenHash(String authTokenHash);

    List<User> findTop10ByOrderByTotalPointsDesc();
}
