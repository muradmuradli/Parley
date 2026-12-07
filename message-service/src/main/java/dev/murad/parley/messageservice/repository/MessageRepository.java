package dev.murad.parley.messageservice.repository;

import dev.murad.parley.messageservice.domain.Message;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface MessageRepository extends JpaRepository<Message, UUID> {
}
