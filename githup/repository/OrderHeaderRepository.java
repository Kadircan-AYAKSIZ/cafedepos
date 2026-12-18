package com.cafedepos.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.cafedepos.entity.OrderHeader;

public interface OrderHeaderRepository extends JpaRepository<OrderHeader, Integer> {

    /** Sipariş panosu ve gün özeti: verilen andan sonraki siparişler, satırları ve ürünleriyle. */
    @Query("""
            select distinct o from OrderHeader o
              left join fetch o.orderLines l
              left join fetch l.product
            where o.createdDate >= :from
            order by o.createdDate
            """)
    List<OrderHeader> findSince(@Param("from") LocalDateTime from);

    @Query("""
            select o from OrderHeader o
              left join fetch o.orderLines l
              left join fetch l.product
            where o.orderId = :id
            """)
    java.util.Optional<OrderHeader> findDetail(@Param("id") int orderId);
}
