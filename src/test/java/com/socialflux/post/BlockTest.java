package com.socialflux.post;

import com.socialflux.post.service.Maintenance;
import com.socialflux.post.support.AbstractPostTest;
import com.socialflux.post.support.Http;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bloqueio entre usuários (cópia local de {@code block.*}): nenhum dos dois vê o conteúdo do outro, em NENHUMA rota e nos dois
 * sentidos, com o mesmo 404 de "não existe"; um terceiro continua vendo os dois; desbloquear devolve a visibilidade.
 */
class BlockTest extends AbstractPostTest {

    @Autowired
    private Maintenance maintenance;

    private boolean visible(TestUser viewer, String postId) {
        return get(viewer, "/api/postagens/" + postId).status() == 200;
    }

    @Test
    void blockedUsersCannotSeeEachOthersPostsInEitherDirection() {
        TestUser ana = newUser();
        TestUser bia = newUser();
        TestUser carol = newUser();
        String anaPost = post(ana, "da ana");
        String biaPost = post(bia, "da bia");
        block(ana, bia);

        assertThat(visible(ana, biaPost)).isFalse();
        assertThat(visible(bia, anaPost)).isFalse();
        Http.Response hidden = get(bia, "/api/postagens/" + anaPost);
        assertThat(hidden.json()).containsEntry("codigo", "postagem_nao_encontrada");
        // Quem não está envolvido continua vendo os dois, e cada um vê o próprio conteúdo.
        assertThat(visible(carol, anaPost)).isTrue();
        assertThat(visible(carol, biaPost)).isTrue();
        assertThat(visible(ana, anaPost)).isTrue();
        assertThat(visible(bia, biaPost)).isTrue();
    }

    @Test
    void theBlockHidesThePostFromTheFeedEvenWhenAFollowEdgeStillExists() {
        TestUser ana = newUser();
        TestUser bia = newUser();
        follow(ana, bia);   // a aresta pode demorar a sumir (eventos de filas diferentes): o bloqueio vence
        follow(bia, ana);
        String anaPost = post(ana, "da ana");
        String biaPost = post(bia, "da bia");
        assertThat(ids(get(ana, "/api/postagens/feed"))).contains(biaPost, anaPost);

        block(ana, bia);

        assertThat(ids(get(ana, "/api/postagens/feed"))).containsExactly(anaPost);
        assertThat(ids(get(bia, "/api/postagens/feed"))).containsExactly(biaPost);
    }

    @Test
    void theAuthorProfileListIs404InBothDirectionsAndIdenticalToAMissingUser() {
        TestUser ana = newUser();
        TestUser bia = newUser();
        post(bia, "da bia");
        block(ana, bia);

        Http.Response blockedView = get(ana, "/api/postagens?autor=" + bia.id);
        Http.Response reverseView = get(bia, "/api/postagens?autor=" + ana.id);
        Http.Response missing = get(ana, "/api/postagens?autor=" + UUID.randomUUID());

        assertThat(blockedView.status()).isEqualTo(404);
        assertThat(blockedView.json()).containsEntry("codigo", "usuario_nao_encontrado");
        assertThat(reverseView.status()).isEqualTo(404);
        assertThat(blockedView.body()).isEqualTo(missing.body());
        assertThat(get(bia, "/api/postagens?autor=" + bia.id).status()).isEqualTo(200);   // o próprio perfil nunca é bloqueio
    }

    @Test
    void repliesLikesAndRepliesToTheOthersPostAreHidden() {
        TestUser ana = newUser();
        TestUser bia = newUser();
        TestUser carol = newUser();
        String anaPost = post(ana, "da ana");
        String carolReply = reply(carol, anaPost, "da carol");
        String biaReply = reply(bia, anaPost, "da bia");
        block(ana, bia);

        // A resposta da bia some para a ana; a da carol fica. A bia nem vê a postagem da ana.
        assertThat(ids(get(ana, "/api/postagens/" + anaPost + "/respostas"))).containsExactly(carolReply);
        assertThat(get(bia, "/api/postagens/" + anaPost + "/respostas").status()).isEqualTo(404);
        assertThat(ids(get(carol, "/api/postagens/" + anaPost + "/respostas"))).containsExactlyInAnyOrder(carolReply, biaReply);
        assertThat(visible(ana, biaReply)).isFalse();

        // Curtir e responder ao conteúdo do outro: 404 igual a "não existe".
        assertThat(like(bia, anaPost).status()).isEqualTo(404);
        assertThat(like(ana, biaReply).status()).isEqualTo(404);
        assertThat(createPost(bia, "oi", anaPost, null).status()).isEqualTo(404);
        assertThat(createPost(ana, "oi", biaReply, null).status()).isEqualTo(404);
        assertThat(delete(ana, biaReply).status()).isEqualTo(404);
    }

    @Test
    void ancestorsStopAtTheFirstBlockedPostAndTheParentNameIsHidden() {
        TestUser ana = newUser();
        TestUser bia = newUser();
        TestUser carol = newUser();
        String root = post(ana, "raiz da ana");
        String middle = reply(bia, root, "meio da bia");
        String leaf = reply(carol, middle, "folha da carol");
        block(ana, bia);

        // A carol e a ana veem a folha, mas a ana não vê a bia (autora do pai) e a bia não vê a ana.
        Http.Response leafForAna = get(ana, "/api/postagens/" + leaf);
        assertThat(leafForAna.status()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> parent = (Map<String, Object>) leafForAna.json().get("pai");
        assertThat(parent.get("autor_username")).isNull();
        assertThat(items(get(ana, "/api/postagens/" + leaf + "/ancestrais"))).isEmpty();   // pai invisível: a cadeia para
        assertThat(ids(get(carol, "/api/postagens/" + leaf + "/ancestrais"))).containsExactlyInAnyOrder(root, middle);
    }

    @Test
    void theBlockedImageIsNot200ForTheOtherSide() {
        TestUser ana = newUser();
        TestUser bia = newUser();
        @SuppressWarnings("unchecked")
        String url = (String) ((Map<String, Object>) createPost(ana, "com imagem", null, png(20, 20)).json().get("imagem")).get("url");
        assertThat(get(bia, url).status()).isEqualTo(200);

        block(bia, ana);

        assertThat(get(bia, url).status()).isEqualTo(404);
        assertThat(get(ana, url).status()).isEqualTo(200);
    }

    @Test
    void unblockingRestoresVisibilityAndABlockInTheOtherDirectionStillHides() {
        TestUser ana = newUser();
        TestUser bia = newUser();
        String biaPost = post(bia, "da bia");
        block(ana, bia);
        block(bia, ana);
        assertThat(visible(ana, biaPost)).isFalse();

        unblock(ana, bia);
        assertThat(visible(ana, biaPost)).as("o bloqueio da bia continua").isFalse();

        unblock(bia, ana);
        assertThat(visible(ana, biaPost)).isTrue();
    }

    @Test
    void outOfOrderDuplicateAndUnknownEventsAreHandled() {
        TestUser ana = newUser();
        TestUser bia = newUser();
        String biaPost = post(bia, "da bia");
        UUID older = newBlockId();
        UUID newer = newBlockId();

        // removed ANTES do created do mesmo bloqueio: o created atrasado não recria o bloqueio (túmulo)
        events.handleBlock(blockEventJson(UUID.randomUUID(), "block.removed.v1", older, ana.id, bia.id, null));
        events.handleBlock(blockEventJson(UUID.randomUUID(), "block.created.v1", older, ana.id, bia.id, Instant.now()));
        assertThat(visible(ana, biaPost)).isTrue();

        // um bloqueio mais novo vale; o created do mais antigo chegando depois não o substitui; o removed do antigo não o derruba
        events.handleBlock(blockEventJson(UUID.randomUUID(), "block.created.v1", newer, ana.id, bia.id, Instant.now()));
        UUID oldest = new UUID(older.getMostSignificantBits() - (1L << 16), older.getLeastSignificantBits());
        events.handleBlock(blockEventJson(UUID.randomUUID(), "block.created.v1", oldest, ana.id, bia.id, Instant.now()));
        events.handleBlock(blockEventJson(UUID.randomUUID(), "block.removed.v1", oldest, ana.id, bia.id, null));
        assertThat(visible(ana, biaPost)).isFalse();
        assertThat(jdbc.sql("select block_id from block_edge where blocker_id = :a").param("a", ana.id)
                .query(UUID.class).single()).isEqualTo(newer);

        // mensagem duplicada (mesmo id) e tipo desconhecido: sem efeito nem erro
        String duplicate = blockEventJson(UUID.randomUUID(), "block.removed.v1", newer, ana.id, bia.id, null);
        events.handleBlock(duplicate);
        events.handleBlock(duplicate);
        events.handleBlock(blockEventJson(UUID.randomUUID(), "block.surprise.v1", UUID.randomUUID(), ana.id, bia.id, null));
        assertThat(visible(ana, biaPost)).isTrue();
        assertThat(jdbc.sql("select count(*) from block_edge where blocker_id = :a").param("a", ana.id)
                .query(Long.class).single()).isZero();
    }

    @Test
    void deletingAnAccountRemovesItsBlocksAndOldTombstonesArePruned() {
        TestUser ana = newUser();
        TestUser bia = newUser();
        TestUser carol = newUser();
        block(ana, bia);
        block(carol, ana);
        UUID oldTombstone = UUID.randomUUID();
        jdbc.sql("insert into block_removed (block_id, removed_at) values (:id, now() - interval '8 days')")
                .param("id", oldTombstone).update();

        deleteProfile(ana);

        assertThat(jdbc.sql("select count(*) from block_edge where blocker_id = :id or blocked_id = :id")
                .param("id", ana.id).query(Long.class).single()).isZero();
        assertThat(maintenance.pruneTombstones()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.sql("select count(*) from block_removed where block_id = :id").param("id", oldTombstone)
                .query(Long.class).single()).isZero();
    }
}
