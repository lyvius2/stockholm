package banghak.stock.engine.adapter.out.persistence.repository

import banghak.stock.engine.adapter.out.persistence.entity.LlmRouteEntity
import banghak.stock.engine.adapter.out.persistence.entity.LlmRouteKey
import banghak.stock.engine.adapter.out.persistence.entity.LlmUsageEntity
import org.springframework.data.jpa.repository.JpaRepository

interface LlmRouteRepository : JpaRepository<LlmRouteEntity, LlmRouteKey>

interface LlmUsageRepository : JpaRepository<LlmUsageEntity, String>
