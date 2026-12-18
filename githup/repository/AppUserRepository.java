package com.cafedepos.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.cafedepos.entity.AppUser;

public interface AppUserRepository extends JpaRepository<AppUser, Integer> {

    Optional<AppUser> findByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    long countByStatus(String status);

    /** Personel listesi: önce onay bekleyenler, sonra aktifler, en son pasifler. */
    @Query("""
            select u from AppUser u
            order by case u.status when 'PENDING' then 0 when 'ACTIVE' then 1 else 2 end, u.username
            """)
    List<AppUser> findStaff();
}
