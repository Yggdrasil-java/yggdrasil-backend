package dev.yggdrasil.backend.infrastructure.bootstrap;

import dev.yggdrasil.backend.application.DecisionEvaluationService;
import dev.yggdrasil.backend.application.MandatorService;
import dev.yggdrasil.backend.application.ModelRevisionService;
import dev.yggdrasil.backend.application.ReferenceListService;
import dev.yggdrasil.core.engine.EvaluationOptions;
import dev.yggdrasil.core.engine.TraceLevel;
import dev.yggdrasil.core.model.AttributeDefinition;
import dev.yggdrasil.core.model.AttributeType;
import dev.yggdrasil.core.model.ConditionGroup;
import dev.yggdrasil.core.model.ConditionLeaf;
import dev.yggdrasil.core.model.DecisionDefinition;
import dev.yggdrasil.core.model.ExecutionStrategy;
import dev.yggdrasil.core.model.FinalRule;
import dev.yggdrasil.core.model.Mandator;
import dev.yggdrasil.core.model.ModelRevision;
import dev.yggdrasil.core.model.Rule;
import dev.yggdrasil.core.model.RuleMode;
import dev.yggdrasil.core.model.ScoreMode;
import dev.yggdrasil.core.model.operator.ComparisonOperator;
import dev.yggdrasil.core.model.operator.ReferenceListOperator;
import dev.yggdrasil.core.model.operator.TemporalOperator;
import dev.yggdrasil.core.profiling.CounterAggregation;
import dev.yggdrasil.core.profiling.CounterDefinition;
import dev.yggdrasil.core.profiling.EventRecord;
import dev.yggdrasil.core.profiling.PrecedentDefinition;
import dev.yggdrasil.core.profiling.PrecedentOperation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Idempotently provisions a complete PIX fraud simulator and backtesting laboratory
 * ({@code banco-pix-demo}) with Reference Lists, Champion v1, Challenger v2, and labeled
 * historical events when {@code yggdrasil.simulator.auto-provision=true}.
 */
@Component
@ConditionalOnProperty(prefix = "yggdrasil.simulator", name = "auto-provision", havingValue = "true")
public class SimulatorEnvironmentProvisioner {

    private static final Logger LOGGER = LoggerFactory.getLogger(SimulatorEnvironmentProvisioner.class);
    private static final String MANDATOR_ID = "banco-pix-demo";
    private static final String MODEL_KEY = "pix.fraud";

    private final MandatorService mandatorService;
    private final ReferenceListService referenceListService;
    private final ModelRevisionService revisionService;
    private final DecisionEvaluationService evaluationService;

    public SimulatorEnvironmentProvisioner(
        MandatorService mandatorService,
        ReferenceListService referenceListService,
        ModelRevisionService revisionService,
        DecisionEvaluationService evaluationService
    ) {
        this.mandatorService = mandatorService;
        this.referenceListService = referenceListService;
        this.revisionService = revisionService;
        this.evaluationService = evaluationService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void provisionIfEmpty() {
        boolean mandatorExists = mandatorService.listAll().stream()
            .anyMatch(mandator -> MANDATOR_ID.equals(mandator.id()));
        if (mandatorExists && !revisionService.listByMandator(MANDATOR_ID, MODEL_KEY).isEmpty()) {
            LOGGER.info("Simulator environment '{}' already provisioned; skipping bootstrap.", MANDATOR_ID);
            return;
        }

        try {
            provisionSimulatorLab();
            LOGGER.info(
                "Simulator environment '{}' provisioned successfully (3 lists, Champion v1, Challenger v2, 13 labeled events).",
                MANDATOR_ID
            );
        } catch (Exception ex) {
            LOGGER.warn("Failed to auto-provision simulator environment '{}': {}", MANDATOR_ID, ex.getMessage(), ex);
        }
    }

    private void provisionSimulatorLab() {
        mandatorService.save(new Mandator(
            MANDATOR_ID,
            "Banco PIX — Laboratório Simulador",
            "Ambiente pronto para Simulador BPMN, Backtesting Champion vs Challenger e Pesquisa Histórica",
            true,
            false
        ));

        referenceListService.upsert(
            MANDATOR_ID,
            "blocked_pix_keys",
            "Chaves PIX de contas laranja e golpistas bloqueados",
            true,
            Set.of("fraude@evil-bank.com", "laranja-01@fake.br", "99988877766", "+5511900000000")
        );
        referenceListService.upsert(
            MANDATOR_ID,
            "risk_countries",
            "Países com alto índice de invasão de conta (ATO) / VPN suspeita",
            true,
            Set.of("RU", "KP", "IR", "NG", "UA")
        );
        referenceListService.upsert(
            MANDATOR_ID,
            "trusted_beneficiaries",
            "Allowlist de recebedores corporativos verificados",
            true,
            Set.of("folha@empresa-segura.com.br", "tesouro@gov.br")
        );

        ModelRevision v1Draft = buildChampionV1Draft();
        ModelRevision v1 = revisionService.createChallenger(MANDATOR_ID, v1Draft);
        revisionService.promote(MANDATOR_ID, v1.id());

        ModelRevision v2Cloned = revisionService.cloneToChallenger(MANDATOR_ID, v1.id());
        ModelRevision v2Updated = buildChallengerV2Update(v2Cloned);
        revisionService.updateChallenger(MANDATOR_ID, v2Cloned.id(), v2Updated);

        seedLabeledHistoricalEvents();
    }

    private ModelRevision buildChampionV1Draft() {
        List<AttributeDefinition> attributes = List.of(
            AttributeDefinition.required("amount", "Valor PIX (BRL)", AttributeType.NUMBER),
            AttributeDefinition.required("payer.accountId", "Conta Pagador", AttributeType.STRING),
            AttributeDefinition.required("payee.pixKey", "Chave PIX Destino", AttributeType.STRING),
            AttributeDefinition.of("device.country", "País do Dispositivo", AttributeType.STRING),
            AttributeDefinition.of("device.isNew", "Dispositivo Novo", AttributeType.BOOLEAN),
            AttributeDefinition.of("device.ip", "IP de Origem", AttributeType.IP_ADDRESS)
        );

        List<CounterDefinition> counters = List.of(
            new CounterDefinition(
                "pix_count_10m",
                "Quantidade de PIX da mesma conta em 10 minutos (Rajada / Smurfing)",
                List.of("payer.accountId"),
                null,
                CounterAggregation.COUNT,
                600L,
                true,
                null
            ),
            new CounterDefinition(
                "pix_sum_24h",
                "Soma de valores PIX da conta em 24 horas (Esvaziamento de conta)",
                List.of("payer.accountId"),
                "amount",
                CounterAggregation.SUM,
                86_400L,
                true,
                null
            ),
            new CounterDefinition(
                "distinct_payees_1h",
                "Quantidade de chaves destino distintas em 1 hora (Pulverização)",
                List.of("payer.accountId"),
                "payee.pixKey",
                CounterAggregation.DISTINCT_COUNT,
                3_600L,
                true,
                null
            )
        );

        List<PrecedentDefinition> precedents = List.of(
            new PrecedentDefinition(
                "seconds_since_last_pix",
                "Segundos decorridos desde o último PIX da conta (detecção de bot)",
                List.of("payer.accountId"),
                null,
                PrecedentOperation.SECONDS_SINCE_PREVIOUS,
                3_600L,
                null
            ),
            new PrecedentDefinition(
                "country_changed",
                "Indica troca súbita de país do dispositivo em relação ao evento anterior",
                List.of("payer.accountId"),
                "device.country",
                PrecedentOperation.CHANGED_FROM_PREVIOUS,
                86_400L,
                null
            )
        );

        List<Rule> rules = List.of(
            Rule.builder("R-ALLOWLIST-TRUSTED", "Recebedor Corporativo Confiável (Allowlist)")
                .description("Libera pagamentos para destinatários corporativos verificados")
                .priority(200)
                .condition(ConditionLeaf.of("payee.pixKey", ReferenceListOperator.IN_LIST, "trusted_beneficiaries"))
                .score(0.0, ScoreMode.SET)
                .decision("APPROVE")
                .reasonCodes("TRUSTED_BENEFICIARY")
                .output(Map.of("channel", "FAST_TRACK"))
                .build(),
            Rule.builder("R-BLACKLIST-KEY", "Chave PIX em Lista Restritiva (Laranja)")
                .description("Bloqueio imediato para chaves conhecidas de fraude")
                .priority(150)
                .condition(ConditionLeaf.of("payee.pixKey", ReferenceListOperator.IN_LIST, "blocked_pix_keys"))
                .score(100.0, ScoreMode.ADD)
                .decision("DECLINE")
                .reasonCodes("BLACKLISTED_PIX_KEY")
                .output(Map.of("action", "BLOCK_INSTANT"))
                .build(),
            Rule.builder("R-ATO-FOREIGN-HIGH", "Account Takeover — País de Risco + Valor Elevado")
                .description("Sessão originada em país de risco movimentando valor relevante")
                .priority(130)
                .condition(ConditionGroup.and(
                    ConditionLeaf.of("device.country", ReferenceListOperator.IN_LIST, "risk_countries"),
                    ConditionLeaf.of("amount", ComparisonOperator.GREATER_THAN_OR_EQUALS, 2000)
                ))
                .score(95.0, ScoreMode.ADD)
                .decision("DECLINE")
                .reasonCodes("ATO_RISK_COUNTRY", "HIGH_VALUE_FOREIGN")
                .output(Map.of("action", "BLOCK_AND_LOCK_SESSION"))
                .build(),
            Rule.builder("R-SMURFING-VELOCITY", "Rajada / Pulverização para Múltiplos Laranjas")
                .description("Múltiplos PIX em 10 min ou 3+ chaves destino distintas em 1 hora")
                .priority(110)
                .condition(ConditionGroup.or(
                    ConditionLeaf.of("pix_count_10m", ComparisonOperator.GREATER_THAN_OR_EQUALS, 3),
                    ConditionLeaf.of("distinct_payees_1h", ComparisonOperator.GREATER_THAN_OR_EQUALS, 3)
                ))
                .score(60.0, ScoreMode.ADD)
                .decision("CHALLENGE")
                .reasonCodes("SMURFING_VELOCITY_BURST")
                .build(),
            Rule.builder("R-ACCOUNT-DRAIN-24H", "Esvaziamento Acumulado em 24h (>= R$ 12.000)")
                .description("Soma de PIX da mesma conta nas últimas 24h excede teto diário")
                .priority(100)
                .condition(ConditionLeaf.of("pix_sum_24h", ComparisonOperator.GREATER_THAN_OR_EQUALS, 12000))
                .score(65.0, ScoreMode.ADD)
                .decision("REVIEW")
                .reasonCodes("ACCOUNT_DRAIN_24H")
                .build(),
            Rule.builder("R-NIGHT-HIGH-VALUE", "PIX de Alto Valor na Madrugada (00:00-05:59)")
                .description("Exige step-up 2FA para valores >= R$ 1.500 durante a madrugada")
                .priority(90)
                .condition(ConditionGroup.and(
                    ConditionLeaf.of("amount", ComparisonOperator.GREATER_THAN_OR_EQUALS, 1500),
                    ConditionLeaf.of("_timestamp", TemporalOperator.TIME_OF_DAY_BETWEEN, List.of("00:00", "05:59"))
                ))
                .score(45.0, ScoreMode.ADD)
                .decision("CHALLENGE")
                .reasonCodes("NIGHT_TIME_HIGH_VALUE")
                .build(),
            Rule.builder("R-HIGH-VALUE", "PIX Acima de R$ 5.000")
                .description("Envia PIX isolado de alto valor para revisão manual")
                .priority(80)
                .condition(ConditionGroup.and(
                    ConditionLeaf.of("amount", ComparisonOperator.GREATER_THAN_OR_EQUALS, 5000),
                    ConditionLeaf.of("payee.pixKey", ReferenceListOperator.NOT_IN_LIST, "trusted_beneficiaries")
                ))
                .score(55.0, ScoreMode.ADD)
                .decision("REVIEW")
                .reasonCodes("HIGH_VALUE_PIX")
                .build(),
            Rule.builder("R-SHADOW-NEW-DEVICE", "[SHADOW] Novo Dispositivo + Valor >= R$ 1.000")
                .description("Regra em observação para calibrar falsos positivos antes de ativar")
                .priority(70)
                .mode(RuleMode.SHADOW)
                .condition(ConditionGroup.and(
                    ConditionLeaf.of("device.isNew", ComparisonOperator.EQUALS, true),
                    ConditionLeaf.of("amount", ComparisonOperator.GREATER_THAN_OR_EQUALS, 1000)
                ))
                .score(35.0, ScoreMode.ADD)
                .decision("CHALLENGE")
                .reasonCodes("NEW_DEVICE_HIGH_VALUE")
                .build()
        );

        List<FinalRule> finalRules = List.of(
            FinalRule.builder("FR-CRITICAL-SCORE", "Bloqueio por Score Crítico (>= 100)")
                .description("Qualquer combinação de sinais que atinja 100+ pontos bloqueia imediatamente")
                .priority(100)
                .condition(ConditionLeaf.of("_score", ComparisonOperator.GREATER_THAN_OR_EQUALS, 100))
                .decision("DECLINE")
                .reasonCodes("SCORE_THRESHOLD_EXCEEDED")
                .output(Map.of("escalatedBy", "FINAL_RULE"))
                .build(),
            FinalRule.builder("FR-MULTI-SIGNAL", "Escalonamento Multi-Sinal (>= 2 regras & score >= 70)")
                .description("Escala para Revisão quando múltiplos sinais moderados coincidem")
                .priority(80)
                .condition(ConditionGroup.and(
                    ConditionLeaf.of("_matchedRuleCount", ComparisonOperator.GREATER_THAN_OR_EQUALS, 2),
                    ConditionLeaf.of("_score", ComparisonOperator.GREATER_THAN_OR_EQUALS, 70)
                ))
                .decision("REVIEW")
                .reasonCodes("MULTI_SIGNAL_RISK")
                .output(Map.of("escalatedBy", "FINAL_RULE"))
                .build()
        );

        return ModelRevision.builder(MANDATOR_ID, MODEL_KEY, "Antifraude PIX Tempo Real")
            .description("Champion v1 cobrindo Lista Restritiva, ATO Internacional, Smurfing, Esvaziamento 24h e Madrugada")
            .executionStrategy(ExecutionStrategy.ALL_MATCHES)
            .attributes(attributes)
            .decisions(DecisionDefinition.fraudDefaults())
            .defaultDecision("APPROVE")
            .counters(counters)
            .precedents(precedents)
            .rules(rules)
            .finalRules(finalRules)
            .build();
    }

    private ModelRevision buildChallengerV2Update(ModelRevision v2) {
        List<Rule> updatedRules = new ArrayList<>();
        for (Rule rule : v2.rules()) {
            if ("R-HIGH-VALUE".equals(rule.id())) {
                updatedRules.add(Rule.builder(rule.id(), "PIX Acima de R$ 3.500 (Mais Rígido)")
                    .description(rule.description())
                    .priority(rule.priority())
                    .mode(RuleMode.ACTIVE)
                    .condition(ConditionGroup.and(
                        ConditionLeaf.of("amount", ComparisonOperator.GREATER_THAN_OR_EQUALS, 3500),
                        ConditionLeaf.of("payee.pixKey", ReferenceListOperator.NOT_IN_LIST, "trusted_beneficiaries")
                    ))
                    .score(65.0, ScoreMode.ADD)
                    .decision("REVIEW")
                    .reasonCodes("HIGH_VALUE_PIX")
                    .build());
            } else if ("R-SHADOW-NEW-DEVICE".equals(rule.id())) {
                updatedRules.add(Rule.builder(rule.id(), "Novo Dispositivo + Valor >= R$ 1.000 (Ativada)")
                    .description(rule.description())
                    .priority(rule.priority())
                    .mode(RuleMode.ACTIVE)
                    .condition(rule.condition())
                    .score(35.0, ScoreMode.ADD)
                    .decision("CHALLENGE")
                    .reasonCodes("NEW_DEVICE_HIGH_VALUE")
                    .build());
            } else {
                updatedRules.add(rule);
            }
        }

        updatedRules.add(Rule.builder("R-BOT-ROUND-BURST", "Bot / Valor Redondo em Sequência (< 30s)")
            .description("Múltiplo de R$ 1.000 disparado em menos de 30s do último PIX")
            .priority(105)
            .condition(ConditionGroup.and(
                ConditionLeaf.of("amount", ComparisonOperator.IS_MULTIPLE_OF, 1000),
                ConditionLeaf.of("seconds_since_last_pix", ComparisonOperator.LESS_THAN_OR_EQUALS, 30)
            ))
            .score(70.0, ScoreMode.ADD)
            .decision("DECLINE")
            .reasonCodes("BOT_ROUND_AMOUNT_BURST")
            .build());

        return new ModelRevision(
            v2.id(),
            v2.mandatorId(),
            v2.key(),
            v2.name(),
            "Challenger v2: limiar R$ 3.500, Novo Dispositivo ativo e detecção de rajada de Bot",
            v2.version(),
            v2.status(),
            v2.executionStrategy(),
            v2.attributes(),
            v2.decisions(),
            v2.defaultDecision(),
            v2.counters(),
            v2.precedents(),
            updatedRules,
            v2.finalRules(),
            v2.defaultOutput()
        );
    }

    private void seedLabeledHistoricalEvents() {
        Instant now = Instant.now();
        Instant nightTimestamp = ZonedDateTime.now(ZoneOffset.UTC)
            .minusDays(1)
            .withHour(3)
            .withMinute(15)
            .withSecond(0)
            .withNano(0)
            .toInstant();

        EvaluationOptions options = new EvaluationOptions(true, TraceLevel.FULL);

        recordSample(options, "pix-01-legit-bakery", now.minusSeconds(1200), 145.50,
            "acc-regular-01", "padaria@pix.br", "BR", false, "177.22.14.8", "GENUINE");
        recordSample(options, "pix-02-trusted-payroll", now.minusSeconds(1080), 18000.00,
            "acc-corp-01", "folha@empresa-segura.com.br", "BR", false, "200.150.10.5", "GENUINE");
        recordSample(options, "pix-03-high-value-legit", now.minusSeconds(960), 5800.00,
            "acc-regular-02", "fornecedor@pix.br", "BR", false, "187.45.10.22", "GENUINE");
        recordSample(options, "pix-04-medium-value-legit", now.minusSeconds(840), 3900.00,
            "acc-regular-03", "loja-moveis@pix.br", "BR", false, "189.20.11.4", "GENUINE");
        recordSample(options, "pix-05-new-device-legit", now.minusSeconds(720), 1850.00,
            "acc-regular-04", "aluguel@imob.br", "BR", true, "177.50.33.19", "GENUINE");
        recordSample(options, "pix-06-night-fraud", nightTimestamp, 2400.00,
            "acc-victim-night", "recebedor-noturno@pix.br", "BR", true, "186.12.77.5", "FRAUD");
        recordSample(options, "pix-07-blacklist-mule", now.minusSeconds(600), 2800.00,
            "acc-victim-01", "fraude@evil-bank.com", "BR", true, "189.10.44.9", "FRAUD");
        recordSample(options, "pix-08-foreign-ato", now.minusSeconds(480), 7400.00,
            "acc-victim-02", "conta-externa@offshore.net", "RU", true, "198.51.100.42", "FRAUD");

        // Bot burst: two round R$ 2.000 PIX transfers 12s apart (caught by Challenger v2 R-BOT-ROUND-BURST)
        recordSample(options, "pix-09-bot-round-1", now.minusSeconds(312), 2000.00,
            "acc-bot-01", "bot-dest-1@pix.br", "BR", true, "177.99.21.10", "FRAUD");
        recordSample(options, "pix-10-bot-round-2", now.minusSeconds(300), 2000.00,
            "acc-bot-01", "bot-dest-2@pix.br", "BR", true, "177.99.21.10", "FRAUD");

        // Smurfing / spraying burst from acc-mule-01 -> triggers Counters + Final Rules
        recordSample(options, "pix-11-smurf-burst-1", now.minusSeconds(90), 4200.00,
            "acc-mule-01", "destino-a@pix.br", "BR", true, "177.88.12.3", "FRAUD");
        recordSample(options, "pix-12-smurf-burst-2", now.minusSeconds(45), 4500.00,
            "acc-mule-01", "destino-b@pix.br", "BR", true, "177.88.12.3", "FRAUD");
        recordSample(options, "pix-13-smurf-burst-3-drain", now.minusSeconds(10), 4000.00,
            "acc-mule-01", "destino-c@pix.br", "BR", true, "177.88.12.3", "FRAUD");
    }

    private void recordSample(
        EvaluationOptions options,
        String eventId,
        Instant timestamp,
        double amount,
        String accountId,
        String pixKey,
        String country,
        boolean isNewDevice,
        String ip,
        String actualLabel
    ) {
        Map<String, Object> facts = Map.of(
            "amount", amount,
            "payer", Map.of("accountId", accountId),
            "payee", Map.of("pixKey", pixKey),
            "device", Map.of("country", country, "isNew", isNewDevice, "ip", ip)
        );
        EventRecord event = new EventRecord(eventId, MANDATOR_ID, timestamp, facts, actualLabel);
        evaluationService.evaluateLive(MANDATOR_ID, MODEL_KEY, event, options);
    }
}
