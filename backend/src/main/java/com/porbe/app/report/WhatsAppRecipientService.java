package com.porbe.app.report;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WhatsAppRecipientService {

    private final WhatsAppRecipientRepository repository;

    public WhatsAppRecipientService(WhatsAppRecipientRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<Response> list() {
        return repository.findAllByOrderByNameAsc().stream().map(WhatsAppRecipient::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<WhatsAppRecipient> active() {
        return repository.findByEnabledTrueOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public boolean hasActive() {
        return repository.existsByEnabledTrue();
    }

    @Transactional
    public Response create(Request request, String username) {
        var number = uniquePhoneNumber(request.phoneNumber(), null);
        return repository.save(new WhatsAppRecipient(request.name().trim(), number, request.enabled(), username)).toResponse();
    }

    @Transactional
    public Response update(Long id, Request request, String username) {
        var recipient = requireRecipient(id);
        recipient.update(request.name().trim(), uniquePhoneNumber(request.phoneNumber(), id), request.enabled(), username);
        return repository.save(recipient).toResponse();
    }

    @Transactional
    public void delete(Long id) {
        repository.delete(requireRecipient(id));
    }

    @Transactional(readOnly = true)
    public WhatsAppRecipient active(Long id) {
        var recipient = requireRecipient(id);
        if (!recipient.isEnabled()) {
            throw new IllegalArgumentException("Activa el destinatario antes de enviar el informe.");
        }
        return recipient;
    }

    private WhatsAppRecipient requireRecipient(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("El destinatario de WhatsApp no existe."));
    }

    /** Deja solo los dígitos y exige que ningún otro destinatario tenga el mismo número. */
    private String uniquePhoneNumber(String value, Long currentId) {
        var number = value.replaceAll("\\D", "");
        if (!number.matches("[1-9][0-9]{7,14}")) {
            throw new IllegalArgumentException("El número debe incluir el código de país y tener entre 8 y 15 dígitos.");
        }
        repository.findByPhoneNumber(number)
                .filter(recipient -> !recipient.getId().equals(currentId))
                .ifPresent(recipient -> {
                    throw new IllegalArgumentException("Ese número de WhatsApp ya está configurado.");
                });
        return number;
    }

    public record Request(
            @NotBlank(message = "Indica un nombre para el destinatario.")
            @Size(max = 80, message = "El nombre del destinatario es demasiado largo.")
            String name,
            @NotBlank(message = "Indica el número de WhatsApp con código de país.")
            @Size(max = 30, message = "El número de WhatsApp es demasiado largo.")
            String phoneNumber,
            boolean enabled) {
    }

    public record Response(Long id, String name, String phoneNumber, boolean enabled, String updatedBy, OffsetDateTime updatedAt) {
    }
}
