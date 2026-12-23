package com.dishaclinic.repository;

import com.dishaclinic.entity.Admin;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AdminRepository extends JpaRepository<Admin, Long> {

    /** The recovery e-mail (no longer a sign-in name). */
    Optional<Admin> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    /** The admin whose photo URL is exactly this (the URL holds a random key). */
    Optional<Admin> findByImage(String image);

    /** Sign-in and forgot-password look the admin up by Login Number. */
    Optional<Admin> findByLoginNumber(Long loginNumber);

    boolean existsByLoginNumber(Long loginNumber);

    /** Rows created before Login Numbers existed. Used once at start-up by AdminAuthMigration. */
    List<Admin> findByLoginNumberIsNullOrderByIdAsc();

    /** Row lock (SELECT ... FOR UPDATE) so an OTP can be used only once even when two requests arrive together. Call inside a transaction. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Admin a where a.loginNumber = :loginNumber")
    Optional<Admin> lockByLoginNumber(@Param("loginNumber") Long loginNumber);

    /** Same row lock, by id. Call inside a transaction. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Admin a where a.id = :id")
    Optional<Admin> lockById(@Param("id") Long id);
}