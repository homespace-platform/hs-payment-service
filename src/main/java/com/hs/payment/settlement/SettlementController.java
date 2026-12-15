package com.hs.payment.settlement;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Only the authenticated Core orchestrator sends these commands, after IPN or chain verification. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/internal/v1/settlements")
public class SettlementController {
    private final JdbcTemplate jdbc;

    public enum State { RESERVED, APPLIED, REFUND_REQUIRED, REFUNDED }

    public record Command(@NotBlank @Size(max = 36) String id,
                          @NotBlank @Pattern(regexp = "SEPAY|ETH") String provider,
                          @NotBlank @Size(max = 64) String transactionNo,
                          @NotBlank @Size(max = 32) String orderId,
                          @Positive int amountVnd, @NotNull State state) {}

    @PostMapping
    @Transactional
    public Command transition(@Valid @RequestBody Command cmd) {
        if (cmd.state() == State.RESERVED) {
            jdbc.update("""
                insert into provider_membership_settlements
                  (id, provider, transaction_no, order_id, amount_vnd, state, updated_at)
                values (?, ?, ?, ?, ?, 'RESERVED', current_timestamp) on conflict do nothing
                """, cmd.id(), cmd.provider(), cmd.transactionNo(), cmd.orderId(), cmd.amountVnd());
        }
        var states = jdbc.queryForList("""
            select state from provider_membership_settlements
            where id=? and provider=? and transaction_no=? and order_id=? and amount_vnd=? for update
            """, String.class, cmd.id(), cmd.provider(), cmd.transactionNo(), cmd.orderId(), cmd.amountVnd());
        if (states.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        State current = State.valueOf(states.getFirst());
        if (current == cmd.state()) return cmd;
        boolean allowed = switch (current) {
            case RESERVED -> cmd.state() == State.APPLIED || cmd.state() == State.REFUND_REQUIRED;
            case REFUND_REQUIRED -> cmd.state() == State.REFUNDED;
            default -> false;
        };
        if (!allowed) throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("update provider_membership_settlements set state=?, updated_at=current_timestamp where id=?",
                cmd.state().name(), cmd.id());
        return cmd;
    }
}
