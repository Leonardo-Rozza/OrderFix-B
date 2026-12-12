package com.leonardorozza.mvgrreparacionesbackend.consent;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

interface ConsentDocumentRepository extends JpaRepository<ConsentDocument, Long> {
    /** Latest published document per type; ties on publication time resolve to the newest row. */
    @Query("""
            select d from ConsentDocument d
            where d.publicadoEn <= current_timestamp
              and not exists (select 1 from ConsentDocument n
                              where n.tipo = d.tipo and n.publicadoEn <= current_timestamp
                                and (n.publicadoEn > d.publicadoEn or (n.publicadoEn = d.publicadoEn and n.id > d.id)))
            order by d.tipo
            """)
    List<ConsentDocument> current();

    @Query("select d from ConsentDocument d where d.id = :id and d.publicadoEn <= current_timestamp")
    Optional<ConsentDocument> published(long id);
}
