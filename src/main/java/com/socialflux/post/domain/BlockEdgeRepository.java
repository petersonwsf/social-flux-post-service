package com.socialflux.post.domain;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Cópia local dos bloqueios ({@code block_edge}) e dos túmulos de bloqueios desfeitos ({@code block_removed}). Cada bloqueio tem
 * um {@code block_id} UUIDv7 próprio: só vale o bloqueio mais novo do par, e um bloqueio desfeito nunca volta.
 */
@Repository
public class BlockEdgeRepository {

    private final JdbcClient jdbc;

    public BlockEdgeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isRemoved(UUID blockId) {
        return jdbc.sql("select exists (select 1 from block_removed where block_id = :id)")
                .param("id", blockId).query(Boolean.class).single();
    }

    /** Existe bloqueio entre os dois, em QUALQUER sentido? É o que esconde um do outro. */
    public boolean existsBetween(UUID a, UUID b) {
        return jdbc.sql("select exists (select 1 from block_edge where (blocker_id = :a and blocked_id = :b) "
                        + "or (blocker_id = :b and blocked_id = :a))")
                .param("a", a).param("b", b).query(Boolean.class).single();
    }

    /** Grava o bloqueio do par; se já houver outro (de outro bloqueio), troca só se este for mais novo (UUIDv7 maior). */
    public void upsert(UUID blockId, UUID blocker, UUID blocked, OffsetDateTime createdAt) {
        jdbc.sql("""
                        insert into block_edge (blocker_id, blocked_id, block_id, created_at)
                        values (:blocker, :blocked, :block, :at)
                        on conflict (blocker_id, blocked_id) do update
                           set block_id = excluded.block_id, created_at = excluded.created_at
                         where block_edge.block_id < excluded.block_id""")
                .param("blocker", blocker).param("blocked", blocked).param("block", blockId).param("at", createdAt)
                .update();
    }

    /** Apaga a linha SOMENTE se ela for deste bloqueio (um {@code removed} antigo não derruba um bloqueio novo). */
    public void deleteIfBlock(UUID blockId, UUID blocker, UUID blocked) {
        jdbc.sql("delete from block_edge where blocker_id = :blocker and blocked_id = :blocked and block_id = :block")
                .param("blocker", blocker).param("blocked", blocked).param("block", blockId).update();
    }

    public void markRemoved(UUID blockId, OffsetDateTime at) {
        jdbc.sql("insert into block_removed (block_id, removed_at) values (:id, :at) on conflict (block_id) do nothing")
                .param("id", blockId).param("at", at).update();
    }

    public int pruneRemovedBefore(OffsetDateTime limit) {
        return jdbc.sql("delete from block_removed where removed_at < :limit").param("limit", limit).update();
    }

    /** Conta excluída: some dos dois lados dos bloqueios locais. */
    public int deleteAllOf(UUID userId) {
        return jdbc.sql("delete from block_edge where blocker_id = :id or blocked_id = :id").param("id", userId).update();
    }
}
