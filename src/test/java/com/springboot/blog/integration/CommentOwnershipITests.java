package com.springboot.blog.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.blog.entity.Comment;
import com.springboot.blog.entity.Post;
import com.springboot.blog.entity.Role;
import com.springboot.blog.entity.User;
import com.springboot.blog.repository.RoleRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CommentOwnershipITests {
    private static final String COMMENTS = "/api/posts/{postId}/comments";
    private static final String COMMENT = COMMENTS + "/{commentId}";
    private static final String PASSWORD = "test-password";
    private static final String ORIGINAL = "Original comment";
    private static final String EDITED = "Edited comment";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private EntityManager entities;
    @Autowired private PasswordEncoder passwords;
    @Autowired private RoleRepository roles;

    private long postId;
    private User author;
    private User reader;
    private User admin;

    @BeforeEach
    void setUp() {
        Role userRole = roles.findByName("ROLE_USER").orElseThrow();
        String passwordHash = passwords.encode(PASSWORD);
        author = saveUser("comment-author", userRole, passwordHash);
        reader = saveUser("comment-reader", userRole, passwordHash);
        admin = saveUser("comment-admin", roles.findByName("ROLE_ADMIN").orElseThrow(), passwordHash);

        postId = savePost("Comment ownership");
        entities.flush();
        entities.clear();
    }

    @Test
    void authorCanReuseTheSameNameAndEmailAcrossCommentsAndPosts() throws Exception {
        long otherPostId = savePost("Second post");
        Map<String, Object> body = Map.of("name", author.getUsername(), "email", author.getEmail(), "message", ORIGINAL);

        long first = createComment(postId, author, body);
        long second = createComment(postId, author, body);
        long third = createComment(otherPostId, author, body);

        var comments = entities.createQuery(
                        "select c from Comment c where c.author.id = :authorId and c.name = :name and c.email = :email",
                        Comment.class)
                .setParameter("authorId", author.getId())
                .setParameter("name", author.getUsername())
                .setParameter("email", author.getEmail())
                .getResultList();
        assertThat(comments).extracting(Comment::getId, c -> c.getPost().getId())
                .containsExactlyInAnyOrder(tuple(first, postId), tuple(second, postId), tuple(third, otherPostId));
    }

    @Test
    void onlyTheSignedInAuthorCanChangeTheCommentAsARegularUser() throws Exception {
        long id = createComment(postId, author, Map.of("name", reader.getUsername(), "email", reader.getEmail(),
                "message", ORIGINAL));
        assertThat(entities.find(Comment.class, id).getAuthor().getId()).isEqualTo(author.getId());

        editComment(reader, id).andExpect(status().isForbidden());
        deleteComment(reader, id).andExpect(status().isForbidden());
        mvc.perform(get(COMMENT, postId, id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value(ORIGINAL));

        editComment(author, id).andExpect(status().isOk()).andExpect(jsonPath("$.message").value(EDITED));
        entities.flush();
        entities.clear();
        mvc.perform(get(COMMENT, postId, id)).andExpect(jsonPath("$.message").value(EDITED));
        deleteComment(author, id).andExpect(status().isOk());
        mvc.perform(get(COMMENT, postId, id)).andExpect(status().isNotFound());
    }

    @Test
    void adminCanModerateAnotherAccountsComment() throws Exception {
        long id = createComment(postId, author, Map.of("name", "Visitor", "message", ORIGINAL));
        editComment(admin, id).andExpect(status().isOk()).andExpect(jsonPath("$.message").value(EDITED));
        assertThat(entities.find(Comment.class, id).getAuthor().getId()).isEqualTo(author.getId());
        deleteComment(admin, id).andExpect(status().isOk());
        mvc.perform(get(COMMENT, postId, id)).andExpect(status().isNotFound());
    }

    @Test
    void anExistingCommentWithoutAnAuthorCanOnlyBeModeratedByAnAdmin() throws Exception {
        Comment legacy = new Comment();
        legacy.setPost(entities.getReference(Post.class, postId));
        legacy.setName(reader.getUsername());
        legacy.setEmail(reader.getEmail());
        legacy.setMessage(ORIGINAL);
        entities.persist(legacy);
        long id = legacy.getId();

        mvc.perform(get(COMMENT, postId, id)).andExpect(status().isOk());
        editComment(reader, id).andExpect(status().isForbidden());
        deleteComment(reader, id).andExpect(status().isForbidden());
        editComment(admin, id).andExpect(status().isOk());
        deleteComment(admin, id).andExpect(status().isOk());
    }

    @Test
    void creatingACommentIgnoresClientSuppliedIdentifiers() throws Exception {
        long originalId = createComment(postId, author, Map.of("name", "First visitor", "message", ORIGINAL));
        long newId = createComment(postId, reader, Map.of("id", originalId, "authorId", author.getId(),
                "name", "Second visitor", "message", "Another comment"));

        assertThat(newId).isNotEqualTo(originalId);
        assertThat(entities.find(Comment.class, newId).getAuthor().getId()).isEqualTo(reader.getId());
        mvc.perform(get(COMMENT, postId, originalId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(ORIGINAL));
    }

    private long createComment(long postId, User user, Map<String, Object> body) throws Exception {
        String response = mvc.perform(post(COMMENTS, postId).with(httpBasic(user.getUsername(), PASSWORD))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        entities.flush();
        entities.clear();
        return json.readTree(response).get("id").asLong();
    }

    private ResultActions editComment(User user, long id) throws Exception {
        return mvc.perform(put(COMMENT, postId, id).with(httpBasic(user.getUsername(), PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("name", "Edited visitor", "message", EDITED))));
    }

    private ResultActions deleteComment(User user, long id) throws Exception {
        return mvc.perform(delete(COMMENT, postId, id).with(httpBasic(user.getUsername(), PASSWORD)));
    }

    private long savePost(String title) {
        Post post = new Post();
        post.setTitle(title);
        post.setContent("Post content");
        post.setDescription("Post description");
        entities.persist(post);
        return post.getId();
    }

    private User saveUser(String name, Role role, String passwordHash) {
        User user = new User();
        user.setUsername(name);
        user.setEmail(name + "@example.com");
        user.setPassword(passwordHash);
        user.getRoles().add(role);
        entities.persist(user);
        return user;
    }
}
