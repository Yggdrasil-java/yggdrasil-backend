package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.EngineMetadataResponse;
import dev.yggdrasil.backend.api.dto.OperatorMetadata;
import dev.yggdrasil.core.engine.TraceLevel;
import dev.yggdrasil.core.model.AttributeType;
import dev.yggdrasil.core.model.DecisionDefinition;
import dev.yggdrasil.core.model.ExecutionStrategy;
import dev.yggdrasil.core.model.LogicalOperator;
import dev.yggdrasil.core.model.RevisionStatus;
import dev.yggdrasil.core.model.RuleMode;
import dev.yggdrasil.core.model.ScoreMode;
import dev.yggdrasil.core.model.operator.ExpectedValueKind;
import dev.yggdrasil.core.model.operator.Operator;
import dev.yggdrasil.core.model.operator.OperatorCategory;
import dev.yggdrasil.core.profiling.CounterAggregation;
import dev.yggdrasil.core.profiling.PrecedentOperation;
import dev.yggdrasil.core.profiling.SortDirection;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/metadata")
public class MetadataController {

    @GetMapping
    public EngineMetadataResponse getMetadata() {
        List<OperatorMetadata> operators = Operator.all().stream()
            .map(op -> new OperatorMetadata(
                op.code(),
                op.category(),
                op.expectedValueKind(),
                op.requiresValue()
            ))
            .toList();

        Map<String, List<String>> attributeTypeOperators = new LinkedHashMap<>();
        for (AttributeType type : AttributeType.values()) {
            attributeTypeOperators.put(
                type.name(),
                type.supportedOperators().stream().map(Operator::code).sorted().toList()
            );
        }

        return new EngineMetadataResponse(
            operators,
            Arrays.asList(OperatorCategory.values()),
            Arrays.asList(ExpectedValueKind.values()),
            attributeTypeOperators,
            Arrays.asList(LogicalOperator.values()),
            Arrays.asList(CounterAggregation.values()),
            Arrays.asList(PrecedentOperation.values()),
            Arrays.asList(RuleMode.values()),
            Arrays.asList(ScoreMode.values()),
            Arrays.asList(ExecutionStrategy.values()),
            Arrays.asList(RevisionStatus.values()),
            Arrays.asList(TraceLevel.values()),
            Arrays.asList(SortDirection.values()),
            DecisionDefinition.fraudDefaults()
        );
    }
}
