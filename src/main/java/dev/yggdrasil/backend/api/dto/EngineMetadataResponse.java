package dev.yggdrasil.backend.api.dto;

import dev.yggdrasil.core.engine.TraceLevel;
import dev.yggdrasil.core.model.DecisionDefinition;
import dev.yggdrasil.core.model.ExecutionStrategy;
import dev.yggdrasil.core.model.LogicalOperator;
import dev.yggdrasil.core.model.RevisionStatus;
import dev.yggdrasil.core.model.RuleMode;
import dev.yggdrasil.core.model.ScoreMode;
import dev.yggdrasil.core.model.operator.ExpectedValueKind;
import dev.yggdrasil.core.model.operator.OperatorCategory;
import dev.yggdrasil.core.profiling.CounterAggregation;
import dev.yggdrasil.core.profiling.PrecedentOperation;
import dev.yggdrasil.core.profiling.SortDirection;

import java.util.List;
import java.util.Map;

/**
 * Full rule engine capability catalog returned by {@code GET /api/v1/metadata}.
 */
public record EngineMetadataResponse(
    List<OperatorMetadata> operators,
    List<OperatorCategory> operatorCategories,
    List<ExpectedValueKind> expectedValueKinds,
    Map<String, List<String>> attributeTypeOperators,
    List<LogicalOperator> logicalOperators,
    List<CounterAggregation> counterAggregations,
    List<PrecedentOperation> precedentOperations,
    List<RuleMode> ruleModes,
    List<ScoreMode> scoreModes,
    List<ExecutionStrategy> executionStrategies,
    List<RevisionStatus> revisionStatuses,
    List<TraceLevel> traceLevels,
    List<SortDirection> sortDirections,
    List<DecisionDefinition> defaultFraudDecisions
) {
}
