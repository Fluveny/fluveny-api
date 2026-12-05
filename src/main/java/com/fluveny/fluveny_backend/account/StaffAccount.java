package com.fluveny.fluveny_backend.account;

/**
 * O que {@code team} lê de uma conta da equipe (história 4.1): o id e o status. Sem e-mail, nome
 * nem hash.
 *
 * @param id o id da conta
 * @param status o status da conta
 */
public record StaffAccount(String id, AccountStatus status) {}
