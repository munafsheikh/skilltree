package com.munafsheikh.skilltree.repo;

import com.munafsheikh.skilltree.domain.SecretAudit;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SecretAuditRepository extends JpaRepository<SecretAudit, Long> {

    List<SecretAudit> findTop200ByTreeIdOrderByIdDesc(Long treeId);
}
