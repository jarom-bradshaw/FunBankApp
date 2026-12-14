package com.jarom.funbankapp.repository;

import com.jarom.funbankapp.model.Account;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface AccountRepository {
    
    // Create operations
    Account createAccount(Account account);
    
    // Read operations
    List<Account> findByUserId(Long userId);
    Optional<Account> findById(Long accountId);
    BigDecimal getBalance(Long accountId);
    
    // Update operations
    void updateBalance(Long accountId, BigDecimal newBalance);
    void updateAccount(Account account);

    /**
     * Atomically adds {@code amount} to the balance.
     * @return number of rows updated (0 if the account does not exist)
     */
    int addToBalance(Long accountId, BigDecimal amount);

    /**
     * Atomically subtracts {@code amount} only if the balance covers it, so two
     * concurrent withdrawals cannot overdraw the account.
     * @return number of rows updated (0 if the account does not exist or funds are insufficient)
     */
    int subtractFromBalanceIfSufficient(Long accountId, BigDecimal amount);
    
    // Delete operations
    void deleteAccount(Long accountId);
    
    // Legacy methods for backward compatibility
    List<Account> findByUser(com.jarom.funbankapp.model.User user);
    List<Account> findByUserAndType(com.jarom.funbankapp.model.User user, String type);
    Double getTotalBalanceByUser(com.jarom.funbankapp.model.User user);
} 