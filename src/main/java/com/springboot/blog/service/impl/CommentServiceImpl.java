package com.springboot.blog.service.impl;

import com.springboot.blog.entity.Comment;
import com.springboot.blog.entity.Post;
import com.springboot.blog.entity.User;
import com.springboot.blog.exception.BlogAPIException;
import com.springboot.blog.exception.ResourceNotFoundException;
import com.springboot.blog.payload.CommentDTO;
import com.springboot.blog.repository.CommentRepository;
import com.springboot.blog.repository.PostRepository;
import com.springboot.blog.repository.UserRepository;
import com.springboot.blog.service.CommentService;
import org.modelmapper.ModelMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class CommentServiceImpl implements CommentService {

    private final CommentRepository commentRepository;
    private final PostRepository postRepository;
    private final UserRepository userRepository;
    private final ModelMapper modelMapper;

    public CommentServiceImpl(CommentRepository commentRepository,
                              PostRepository postRepository,
                              UserRepository userRepository,
                              ModelMapper modelMapper) {
        this.commentRepository = commentRepository;
        this.postRepository = postRepository;
        this.userRepository = userRepository;
        this.modelMapper = modelMapper;
    }

    @Override
    @Transactional
    public CommentDTO addComment(long postId, CommentDTO commentDTO) {
        Post post = postRepository.findById(postId)
                .orElseThrow(() -> new ResourceNotFoundException("Post", "id", postId));

        Comment comment = new Comment();
        comment.setAuthor(currentUser());
        comment.setPost(post);
        applyCommentDetails(comment, commentDTO);

        Comment newComment = commentRepository.save(comment);

        return mapToDTO(newComment);
    }

    @Override
    public List<CommentDTO> findCommentsByPostId(long postId) {
        List<Comment> comments = commentRepository.findByPostId(postId);

        return comments.stream().map(comment -> mapToDTO(comment)).collect(Collectors.toList());
    }

    @Override
    public CommentDTO findByCommentId(long postId, long commentId) {
        return mapToDTO(findCommentOnPost(postId, commentId));
    }

    @Override
    @Transactional
    public CommentDTO updateByCommentId(long postId, long commentId, CommentDTO commentDTO) {
        Comment comment = findCommentOnPost(postId, commentId);
        requireAuthorOrAdmin(comment);
        applyCommentDetails(comment, commentDTO);
        return mapToDTO(comment);
    }

    @Override
    @Transactional
    public void deleteByCommentId(long postId, long commentId) {
        Comment comment = findCommentOnPost(postId, commentId);
        requireAuthorOrAdmin(comment);
        commentRepository.delete(comment);
    }

    private Comment findCommentOnPost(long postId, long commentId) {
        Post post = postRepository.findById(postId)
                .orElseThrow(() -> new ResourceNotFoundException("Post", "id", postId));

        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("Comment", "id", commentId));

        if (comment.getPost().getId() != post.getId())
            throw new BlogAPIException(HttpStatus.NOT_FOUND, "Comment doesn't belong to post");

        return comment;
    }

    private User currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || authentication instanceof AnonymousAuthenticationToken) {
            throw new BlogAPIException(HttpStatus.UNAUTHORIZED, "Sign in to manage comments");
        }
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new BlogAPIException(HttpStatus.UNAUTHORIZED, "Account not found"));
    }

    private void requireAuthorOrAdmin(Comment comment) {
        User user = currentUser();
        if (comment.getAuthor() != null && comment.getAuthor().getId() == user.getId()) {
            return;
        }
        if (user.getRoles().stream().noneMatch(role -> "ROLE_ADMIN".equals(role.getName()))) {
            throw new BlogAPIException(HttpStatus.FORBIDDEN, "Only the author or an administrator can change this comment");
        }
    }

    private void applyCommentDetails(Comment comment, CommentDTO commentDTO) {
        comment.setName(commentDTO.getName());
        comment.setEmail(commentDTO.getEmail());
        comment.setMessage(commentDTO.getMessage());
    }

    private CommentDTO mapToDTO(Comment comment) {
        return modelMapper.map(comment, CommentDTO.class);
    }

}
