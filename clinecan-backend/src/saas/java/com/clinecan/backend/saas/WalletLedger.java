package com.clinecan.backend.saas;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.*;

@Component
@Profile("saas")
@Transactional(propagation=Propagation.MANDATORY)
class WalletLedger {
    private final JdbcTemplate db;

    WalletLedger(JdbcTemplate db) { this.db = db; }

    // Reversals may arrive after credits were spent. Net new inflows against that liability first.
    void post(UUID owner, String kind, int delta, UUID job, UUID project, UUID order) {
        int count = db.update("""
            with changed as (
                update credit_wallet set balance=greatest(0,balance-debt+?), debt=greatest(0,debt-balance-?)
                where owner=? and (? <> 'HOLD' or balance+? >= 0)
                returning owner,balance,debt
            )
            insert into credit_transaction(id,owner,kind,amount,balance_after,debt_after,generation_id,project_id,order_id,created_at)
            select ?,owner,?,?,balance,debt,?,?,?,clock_timestamp() from changed
            """, delta, delta, owner, kind, delta, UUID.randomUUID(), kind, delta, job, project, order);
        if (count != 1) throw new IllegalStateException("Wallet posting rejected");
    }
}
