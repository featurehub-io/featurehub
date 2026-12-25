package io.featurehub.mr.mcp

import io.featurehub.db.api.McpAccessMode
import io.featurehub.db.api.McpClientInfo
import io.featurehub.db.api.McpClientPolicy
import io.featurehub.db.api.McpPolicy
import io.featurehub.db.api.McpProductionWrites
import io.featurehub.db.api.McpSkill
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import jakarta.ws.rs.core.SecurityContext

import java.time.Duration

class McpTestSupport {
  static McpClientInfo claude = new McpClientInfo('https://claude.ai/oauth/mcp-client', 'Claude', 'claude.ai', 'claude.ai', true)

  static McpPolicy policy(McpProductionWrites writes = McpProductionWrites.DENY, Set<McpSkill> disabledSkills = [] as Set) {
    return new McpPolicy(McpAccessMode.EVERYONE, Duration.ofDays(1), Duration.ofMinutes(30), McpClientPolicy.ANY,
      [] as Set, writes, false, [] as Set, disabledSkills)
  }

  static McpRequestContext context(String scope, McpProductionWrites writes = McpProductionWrites.DENY,
                                   SecurityContext securityContext = [isSecure: { true }] as SecurityContext,
                                   Set<McpSkill> disabledSkills = [] as Set) {
    return new McpRequestContext(UUID.randomUUID(),
      new Person().id(new PersonId().id(UUID.randomUUID())).email('ling@kwong.example'),
      UUID.randomUUID(), scope, claude, policy(writes, disabledSkills), securityContext)
  }
}
