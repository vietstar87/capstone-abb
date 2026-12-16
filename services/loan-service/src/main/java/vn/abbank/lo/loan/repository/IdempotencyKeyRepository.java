package vn.abbank.lo.loan.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.abbank.lo.loan.model.IdempotencyKey;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, IdempotencyKey.Id> {}
