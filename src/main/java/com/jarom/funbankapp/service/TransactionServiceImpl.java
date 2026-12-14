package com.jarom.funbankapp.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jarom.funbankapp.dto.TransactionDTO;
import com.jarom.funbankapp.dto.TransactionRequest;
import com.jarom.funbankapp.dto.TransactionUpdateRequest;
import com.jarom.funbankapp.dto.TransferRequest;
import com.jarom.funbankapp.exception.ForbiddenException;
import com.jarom.funbankapp.exception.ResourceNotFoundException;
import com.jarom.funbankapp.model.Transaction;
import com.jarom.funbankapp.model.User;
import com.jarom.funbankapp.repository.AccountRepository;
import com.jarom.funbankapp.repository.TransactionRepository;
import com.jarom.funbankapp.repository.UserRepository;

/**
 * Implementation of TransactionService
 * Handles business logic for transaction operations.
 *
 * Every operation that touches an account first checks that the authenticated
 * user owns it. Creating a deposit or withdrawal also updates the account
 * balance in the same database transaction, so the balance and the
 * transaction history cannot drift apart.
 */
@Service
public class TransactionServiceImpl implements TransactionService {

    private static final String TYPE_DEPOSIT = "deposit";
    private static final String TYPE_WITHDRAW = "withdraw";

    private final TransactionRepository transactionRepository;
    private final UserRepository userRepository;
    private final AccountRepository accountRepository;

    public TransactionServiceImpl(TransactionRepository transactionRepository,
                                  UserRepository userRepository,
                                  AccountRepository accountRepository) {
        this.transactionRepository = transactionRepository;
        this.userRepository = userRepository;
        this.accountRepository = accountRepository;
    }

    @Override
    public List<TransactionDTO> getRecentTransactions(String username, int limit) {
        User user = requireUser(username);

        List<Transaction> transactions = transactionRepository.getRecentTransactions(user.getId(), limit);
        return transactions.stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public TransactionDTO createTransaction(String username, TransactionRequest request) {
        User user = requireUser(username);
        requireOwnedAccount(request.getAccountId(), user.getId());

        // Set transaction date if not provided
        Timestamp transactionDate = request.getTransactionDate();
        if (transactionDate == null) {
            transactionDate = new Timestamp(System.currentTimeMillis());
        }

        // Update the balance first: a withdrawal without enough funds fails here,
        // before anything is written to the transaction history.
        applyBalanceChange(request.getAccountId(), request.getType(), request.getAmount());

        int result;
        if (request.getCategory() != null && !request.getCategory().trim().isEmpty()) {
            result = transactionRepository.logTransaction(
                request.getAccountId(),
                request.getType(),
                request.getAmount(),
                request.getCategory(),
                request.getDescription(),
                transactionDate
            );
        } else {
            result = transactionRepository.logTransaction(
                request.getAccountId(),
                request.getType(),
                request.getAmount(),
                request.getDescription()
            );
        }

        if (result <= 0) {
            // Throwing rolls back the balance change made above
            throw new IllegalStateException("Failed to create transaction");
        }

        TransactionDTO transactionDTO = new TransactionDTO();
        transactionDTO.setAccountId(request.getAccountId());
        transactionDTO.setType(request.getType());
        transactionDTO.setAmount(request.getAmount());
        transactionDTO.setCategory(request.getCategory());
        transactionDTO.setDescription(request.getDescription());
        transactionDTO.setTransactionDate(transactionDate);
        transactionDTO.setCreatedAt(new Timestamp(System.currentTimeMillis()));

        return transactionDTO;
    }

    @Override
    @Transactional
    public Map<String, TransactionDTO> transferBetweenAccounts(String username, TransferRequest request) {
        User user = requireUser(username);

        if (request.getSourceAccountId().equals(request.getDestinationAccountId())) {
            throw new IllegalArgumentException("Source and destination accounts must be different");
        }
        if (request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Transfer amount must be greater than zero");
        }

        requireOwnedAccount(request.getSourceAccountId(), user.getId());
        requireOwnedAccount(request.getDestinationAccountId(), user.getId());

        Timestamp transferDate = new Timestamp(System.currentTimeMillis());
        String description = request.getDescription() != null ? request.getDescription() : "Transfer";
        String category = request.getCategory() != null ? request.getCategory() : "Transfer";

        // Withdrawal from the source account (fails with "Insufficient funds" if needed)
        TransactionRequest withdrawalRequest = new TransactionRequest();
        withdrawalRequest.setAccountId(request.getSourceAccountId());
        withdrawalRequest.setType(TYPE_WITHDRAW);
        withdrawalRequest.setAmount(request.getAmount());
        withdrawalRequest.setDescription("Transfer to account: " + description);
        withdrawalRequest.setCategory(category);
        withdrawalRequest.setTransactionDate(transferDate);

        TransactionDTO withdrawalTransaction = createTransaction(username, withdrawalRequest);

        // Deposit into the destination account. Both legs run in this method's
        // transaction, so a failure here also undoes the withdrawal.
        TransactionRequest depositRequest = new TransactionRequest();
        depositRequest.setAccountId(request.getDestinationAccountId());
        depositRequest.setType(TYPE_DEPOSIT);
        depositRequest.setAmount(request.getAmount());
        depositRequest.setDescription("Transfer from account: " + description);
        depositRequest.setCategory(category);
        depositRequest.setTransactionDate(transferDate);

        TransactionDTO depositTransaction = createTransaction(username, depositRequest);

        Map<String, TransactionDTO> result = new HashMap<>();
        result.put("withdrawal", withdrawalTransaction);
        result.put("deposit", depositTransaction);

        return result;
    }

    @Override
    public Map<String, BigDecimal> getSpendingByCategory(String username, int days) {
        User user = requireUser(username);

        return transactionRepository.getSpendingByCategory(user.getId(), days);
    }

    @Override
    public Map<String, Object> getTransactionSummary(String username, int days) {
        User user = requireUser(username);

        Map<String, BigDecimal> categories = transactionRepository.getSpendingByCategory(user.getId(), days);

        Map<String, Object> summary = new HashMap<>();
        summary.put("spendingByCategory", categories);
        summary.put("totalSpending", categories.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        summary.put("days", days);
        summary.put("userId", user.getId());

        return summary;
    }

    @Override
    public Map<String, Object> getTransactionTrends(String username, int months) {
        User user = requireUser(username);

        Map<String, Object> trends = new HashMap<>();
        trends.put("userId", user.getId());
        trends.put("months", months);
        trends.put("totalTransactions", transactionRepository.getTotalTransactionsInMonths(user.getId(), months));
        trends.put("totalSpending", transactionRepository.getTotalSpendingInMonths(user.getId(), months));
        trends.put("averageTransactionAmount", transactionRepository.getAverageTransactionAmountInMonths(user.getId(), months));

        return trends;
    }

    @Override
    public Map<String, Object> getMonthlyAnalysis(String username, int year) {
        User user = requireUser(username);

        Map<String, Object> monthly = new HashMap<>();
        monthly.put("userId", user.getId());
        monthly.put("year", year);
        monthly.put("monthlySpending", transactionRepository.getMonthlySpendingByYear(user.getId(), year));
        monthly.put("monthlyTransactions", transactionRepository.getMonthlyTransactionCountByYear(user.getId(), year));
        monthly.put("topCategories", transactionRepository.getTopCategoriesByYear(user.getId(), year));

        return monthly;
    }

    @Override
    public List<TransactionDTO> getTransactionsByAccount(String username, Long accountId) {
        User user = requireUser(username);
        requireOwnedAccount(accountId, user.getId());

        List<Transaction> transactions = transactionRepository.findByAccountId(accountId);
        return transactions.stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    /**
     * Edits the transaction record only. Account balances are not recalculated
     * on edit or delete, because older records may not have changed a balance
     * when they were created.
     */
    @Override
    @Transactional
    public TransactionDTO updateTransaction(String username, Long transactionId, TransactionUpdateRequest request) {
        User user = requireUser(username);
        Transaction existingTransaction = requireOwnedTransaction(transactionId, user.getId());

        // Moving a transaction requires owning the target account too
        if (request.getAccountId() != null) {
            requireOwnedAccount(request.getAccountId(), user.getId());
        }

        existingTransaction.setAmount(request.getAmount());
        existingTransaction.setDescription(request.getDescription());
        existingTransaction.setCategory(request.getCategory());
        existingTransaction.setType(request.getType());
        if (request.getTransactionDate() != null) {
            existingTransaction.setTransactionDate(Timestamp.valueOf(request.getTransactionDate()));
        }
        existingTransaction.setAccountId(request.getAccountId());

        Transaction updatedTransaction = transactionRepository.save(existingTransaction);
        return convertToDTO(updatedTransaction);
    }

    @Override
    @Transactional
    public TransactionDTO patchTransaction(String username, Long transactionId, TransactionUpdateRequest request) {
        User user = requireUser(username);
        Transaction existingTransaction = requireOwnedTransaction(transactionId, user.getId());

        // Update only provided fields (partial update)
        if (request.getAmount() != null) {
            existingTransaction.setAmount(request.getAmount());
        }
        if (request.getDescription() != null) {
            existingTransaction.setDescription(request.getDescription());
        }
        if (request.getCategory() != null) {
            existingTransaction.setCategory(request.getCategory());
        }
        if (request.getType() != null) {
            existingTransaction.setType(request.getType());
        }
        if (request.getTransactionDate() != null) {
            existingTransaction.setTransactionDate(Timestamp.valueOf(request.getTransactionDate()));
        }
        if (request.getAccountId() != null) {
            requireOwnedAccount(request.getAccountId(), user.getId());
            existingTransaction.setAccountId(request.getAccountId());
        }

        Transaction updatedTransaction = transactionRepository.save(existingTransaction);
        return convertToDTO(updatedTransaction);
    }

    @Override
    public TransactionDTO getTransactionById(String username, Long transactionId) {
        User user = requireUser(username);
        return convertToDTO(requireOwnedTransaction(transactionId, user.getId()));
    }

    @Override
    @Transactional
    public void deleteTransaction(String username, Long transactionId) {
        User user = requireUser(username);
        requireOwnedTransaction(transactionId, user.getId());

        transactionRepository.deleteById(transactionId);
    }

    @Override
    @Transactional
    public int deleteTransactionsByAccount(String username, Long accountId) {
        User user = requireUser(username);
        requireOwnedAccount(accountId, user.getId());

        return transactionRepository.deleteByAccountId(accountId);
    }

    // ----- helpers -----

    private User requireUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    /**
     * Throws 403 unless the account exists and belongs to the user. A missing
     * account also returns 403, so callers cannot probe which account IDs exist.
     */
    private void requireOwnedAccount(Long accountId, Long userId) {
        if (accountId == null || !transactionRepository.isAccountOwnedByUser(accountId, userId)) {
            throw new ForbiddenException("You don't own this account");
        }
    }

    private Transaction requireOwnedTransaction(Long transactionId, Long userId) {
        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));

        if (!transactionRepository.isAccountOwnedByUser(transaction.getAccountId(), userId)) {
            throw new ForbiddenException("You don't own this transaction");
        }
        return transaction;
    }

    /**
     * Deposits add to the balance; withdrawals subtract only if the balance
     * covers them. Both are single atomic UPDATE statements. Other types
     * (such as a one-sided "transfer" record) do not change the balance.
     */
    private void applyBalanceChange(Long accountId, String type, BigDecimal amount) {
        if (TYPE_DEPOSIT.equals(type)) {
            if (accountRepository.addToBalance(accountId, amount) == 0) {
                throw new ResourceNotFoundException("Account not found");
            }
        } else if (TYPE_WITHDRAW.equals(type)) {
            if (accountRepository.subtractFromBalanceIfSufficient(accountId, amount) == 0) {
                throw new IllegalArgumentException("Insufficient funds");
            }
        }
    }

    private TransactionDTO convertToDTO(Transaction transaction) {
        TransactionDTO dto = new TransactionDTO();
        dto.setId(transaction.getId());
        dto.setAccountId(transaction.getAccountId());
        dto.setType(transaction.getType());
        dto.setAmount(transaction.getAmount());
        dto.setCategory(transaction.getCategory());
        dto.setDescription(transaction.getDescription());
        dto.setTransactionDate(transaction.getTransactionDate());
        dto.setCreatedAt(transaction.getCreatedAt());
        return dto;
    }
}
