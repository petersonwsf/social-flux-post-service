-- Bloqueios entre usuários (block.*): cópia local, só o necessário para esconder o conteúdo. O dono desta informação é o grafo.
-- A linha existe no sentido de quem bloqueou, mas o efeito vale nos dois sentidos (nenhum dos dois vê o outro).
create table block_edge (
    blocker_id  uuid not null,
    blocked_id  uuid not null,
    block_id    uuid not null,                              -- UUIDv7 do bloqueio: o mais novo do par vence evento fora de ordem
    created_at  timestamp with time zone not null,
    primary key (blocker_id, blocked_id)
);
create index idx_block_edge_blocked on block_edge (blocked_id, blocker_id);

-- "Túmulos" de bloqueios desfeitos: um block.created atrasado de um bloqueio já desfeito não recria a linha (podados após 7 dias).
create table block_removed (
    block_id    uuid primary key,
    removed_at  timestamp with time zone not null
);
