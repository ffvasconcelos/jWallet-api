package io.github.ffvasconcelos.jwallet.transfer.infrastructure;

import io.github.ffvasconcelos.jwallet.transfer.domain.Transfer;
import org.jspecify.annotations.NonNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.Optional;
import java.util.List;

public interface SpringDataTransferRepository extends JpaRepository<Transfer, UUID> {
    @Override
    @EntityGraph(attributePaths = {"sourceWallet", "targetWallet"})
    Optional<Transfer> findById(@NonNull UUID id);

    @Override
    @EntityGraph(attributePaths = {"sourceWallet", "targetWallet"})
    List<Transfer> findAll();

    @EntityGraph(attributePaths = {"sourceWallet", "targetWallet"})
    @Query(value = "select t from Transfer t where t.sourceWallet.id = :walletId or t.targetWallet.id = :walletId",
            countQuery = "select count(t) from Transfer t where t.sourceWallet.id = :walletId or t.targetWallet.id = :walletId")
    Page<Transfer> findByWalletId(@Param("walletId") UUID walletId, Pageable pageable);

}
