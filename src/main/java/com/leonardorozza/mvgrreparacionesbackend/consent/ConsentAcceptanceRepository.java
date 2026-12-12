package com.leonardorozza.mvgrreparacionesbackend.consent;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

interface ConsentAcceptanceRepository extends JpaRepository<ConsentAcceptance, Long> {
    @Query("select a.documentId from ConsentAcceptance a where a.userId = :userId and a.documentId in :documents")
    List<Long> acceptedDocuments(long userId, Collection<Long> documents);

    List<ConsentAcceptance> findByUserIdOrderByAceptadoEnDescIdDesc(long userId);
}
