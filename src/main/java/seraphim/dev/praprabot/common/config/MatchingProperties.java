package seraphim.dev.praprabot.common.config;

import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import seraphim.dev.praprabot.matching.MatchingWeights;

/**
 * Настраиваемые веса качества пары (ТЗ v2.0 §18). Количество пар и совпадение
 * региона обрабатываются алгоритмом как отдельные доминирующие критерии.
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.matching")
public class MatchingProperties {

    @Min(0)
    private long mutualWant = 100;
    @Min(0)
    private long oneSidedWant = 40;
    @Min(0)
    private long mutualAvoid = 120;
    @Min(0)
    private long oneSidedAvoid = 60;
    @Min(0)
    private long repeatPair = 80;
    @Min(0)
    private long repeatExtra = 40;
    @Min(0)
    private long newcomerMixed = 50;
    @Min(0)
    private long waitingPriority = 60;
    @Min(0)
    private long temporaryPriority = 80;

    public MatchingWeights toWeights() {
        return new MatchingWeights(mutualWant, oneSidedWant, mutualAvoid, oneSidedAvoid, repeatPair,
                repeatExtra, newcomerMixed, waitingPriority, temporaryPriority);
    }
}
