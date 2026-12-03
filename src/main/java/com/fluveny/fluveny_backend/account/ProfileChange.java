package com.fluveny.fluveny_backend.account;

/**
 * A troca de nome, país, pronomes, escolhas do Avatar e gostos do Swipe do Aluno (histórias 2.9,
 * 3.2 e 3.4, FR-5, FR-13, FR-21): cada campo é {@code null} se não muda; um {@link Value} com
 * {@code null} dentro limpa o campo (nos pronomes, volta a they/them). No {@code avatar}, cada
 * campo com valor é gravado por cima do anterior e os nulos não mudam (merge por campo); nos {@code
 * likes}, cada item vem por cima do anterior e os outros ficam (merge por item). Passa só por
 * {@link StudentProfiles#updateProfile}, a única porta de escrita deles.
 *
 * @param name o nome novo, com as regras do cadastro (até 60 caracteres)
 * @param country o país novo: o {@code name} em inglês de um país de {@code countries.json}
 * @param pronounSet os pronomes novos
 * @param avatar as escolhas do Avatar a gravar, campo a campo; {@code null} não muda nenhuma
 * @param likes os gostos do Swipe a gravar, item a item; {@code null} não muda nenhum
 */
public record ProfileChange(
        Value<String> name,
        Value<String> country,
        Value<PronounSet> pronounSet,
        StudentAvatar avatar,
        StudentLikes likes) {

    /** Sem o avatar nem os gostos (a Conta e o Diálogo, história 2.9). */
    public ProfileChange(Value<String> name, Value<String> country, Value<PronounSet> pronounSet) {
        this(name, country, pronounSet, null, null);
    }

    /** Sem os gostos (o Avatar, história 3.2). */
    public ProfileChange(
            Value<String> name,
            Value<String> country,
            Value<PronounSet> pronounSet,
            StudentAvatar avatar) {
        this(name, country, pronounSet, avatar, null);
    }

    /** Só os gostos do Swipe (história 3.4). */
    public static ProfileChange likes(StudentLikes likes) {
        return new ProfileChange(null, null, null, null, likes);
    }

    /** Se algum campo muda. */
    public boolean isEmpty() {
        return this.name == null
                && this.country == null
                && this.pronounSet == null
                && (this.avatar == null || this.avatar.isEmpty())
                && (this.likes == null || this.likes.isEmpty());
    }

    /** Sem os valores (dado pessoal). */
    @Override
    public String toString() {
        return "ProfileChange[name="
                + (this.name != null)
                + ", country="
                + (this.country != null)
                + ", pronounSet="
                + (this.pronounSet != null)
                + ", avatar="
                + (this.avatar != null && !this.avatar.isEmpty())
                + ", likes="
                + (this.likes != null && !this.likes.isEmpty())
                + "]";
    }

    /**
     * O valor novo de um campo.
     *
     * @param value o valor; {@code null} limpa o campo
     */
    public record Value<T>(T value) {

        public static <T> Value<T> of(T value) {
            return new Value<>(value);
        }

        @Override
        public String toString() {
            return "Value[***]";
        }
    }
}
