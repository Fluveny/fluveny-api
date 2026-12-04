package com.fluveny.fluveny_backend.content.activity;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.swagger.v3.oas.annotations.media.DiscriminatorMapping;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Atividade completa, com os campos {@code x-fluveny-secret}: usada pelo corretor e pela prévia
 * (AD-6). Uma variante por Tipo, discriminada por {@code type}.
 */
@JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.EXISTING_PROPERTY,
        property = "type",
        visible = true)
@Schema(
        oneOf = {
            ChoiceActivity.class,
            DialogueActivity.class,
            CardsActivity.class,
            ExpressionActivity.class,
            SpeechActivity.class,
            MatchActivity.class,
            GapsActivity.class,
            FreeActivity.class,
            GrammarActivity.class,
            AvatarActivity.class,
            ReadingActivity.class,
            SwipeActivity.class,
            BuildActivity.class,
            VennActivity.class
        },
        discriminatorProperty = "type",
        discriminatorMapping = {
            @DiscriminatorMapping(value = ChoiceActivity.TYPE, schema = ChoiceActivity.class),
            @DiscriminatorMapping(value = DialogueActivity.TYPE, schema = DialogueActivity.class),
            @DiscriminatorMapping(value = CardsActivity.TYPE, schema = CardsActivity.class),
            @DiscriminatorMapping(
                    value = ExpressionActivity.TYPE,
                    schema = ExpressionActivity.class),
            @DiscriminatorMapping(value = SpeechActivity.TYPE, schema = SpeechActivity.class),
            @DiscriminatorMapping(value = MatchActivity.TYPE, schema = MatchActivity.class),
            @DiscriminatorMapping(value = GapsActivity.TYPE, schema = GapsActivity.class),
            @DiscriminatorMapping(value = FreeActivity.TYPE, schema = FreeActivity.class),
            @DiscriminatorMapping(value = GrammarActivity.TYPE, schema = GrammarActivity.class),
            @DiscriminatorMapping(value = AvatarActivity.TYPE, schema = AvatarActivity.class),
            @DiscriminatorMapping(value = ReadingActivity.TYPE, schema = ReadingActivity.class),
            @DiscriminatorMapping(value = SwipeActivity.TYPE, schema = SwipeActivity.class),
            @DiscriminatorMapping(value = BuildActivity.TYPE, schema = BuildActivity.class),
            @DiscriminatorMapping(value = VennActivity.TYPE, schema = VennActivity.class)
        })
public sealed interface Activity
        permits ChoiceActivity,
                DialogueActivity,
                CardsActivity,
                ExpressionActivity,
                SpeechActivity,
                MatchActivity,
                GapsActivity,
                FreeActivity,
                GrammarActivity,
                AvatarActivity,
                ReadingActivity,
                SwipeActivity,
                BuildActivity,
                VennActivity {

    String type();

    String activityKey();
}
