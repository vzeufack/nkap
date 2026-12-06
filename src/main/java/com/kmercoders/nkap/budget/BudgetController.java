package com.kmercoders.nkap.budget;

import com.kmercoders.nkap.account.AccountSidebarModel;
import com.kmercoders.nkap.appuser.AppUser;
import com.kmercoders.nkap.appuser.AppUserService;
import com.kmercoders.nkap.category.BudgetCategory;
import com.kmercoders.nkap.category.Category;
import com.kmercoders.nkap.category.CategoryFunding;
import com.kmercoders.nkap.category.CategoryService;
import com.kmercoders.nkap.transaction.Direction;
import com.kmercoders.nkap.transaction.TransactionService;
import com.kmercoders.nkap.transaction.TransactionSummaryDTO;
import com.kmercoders.nkap.transaction.TransactionType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/budgets")
public class BudgetController {

    private final BudgetService budgetService;
    private final AppUserService appUserService;
    private final TransactionService transactionService;
    private final CategoryService categoryService;
    private final AccountSidebarModel accountSidebarModel;

    public BudgetController(BudgetService budgetService, AppUserService appUserService,
                            TransactionService transactionService, CategoryService categoryService,
                            AccountSidebarModel accountSidebarModel) {
        this.budgetService       = budgetService;
        this.appUserService      = appUserService;
        this.transactionService  = transactionService;
        this.categoryService     = categoryService;
        this.accountSidebarModel = accountSidebarModel;
    }

    @GetMapping("/")
    public String showCurrentBudget(Model model) {
        AppUser appUser = appUserService.getAuthenticatedUser();
        LocalDate today = LocalDate.now();
        Month currentMonth = today.getMonth();
        int currentYear = today.getYear();

        Budget budget = budgetService.findByAppUserIdAndMonthAndYear(appUser.getId(), currentMonth, currentYear);
        model.addAttribute("appUser", appUser);
        model.addAttribute("budget", budget);
        model.addAttribute("currentMonth", currentMonth + " " + currentYear);
        model.addAttribute("currentMonthValue", currentMonth.name());
        model.addAttribute("currentYearValue", currentYear);
        accountSidebarModel.populate(model);

        if (budget != null) {
            Map<Long, List<BudgetCategory>> categoriesByGroup = budget.getBudgetCategories()
                .stream()
                .sorted(Comparator
                    .<BudgetCategory, Boolean>comparing(bc -> !bc.getCategory().getGroup().isDefault())
                    .thenComparing(bc -> bc.getCategory().getGroup().getName(), String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(bc -> bc.getCategory().getName(), String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.groupingBy(
                    bc -> bc.getCategory().getGroup().getId(),
                    LinkedHashMap::new,
                    Collectors.toList()
                ));
            model.addAttribute("categoriesByGroup", categoriesByGroup);
            model.addAttribute("categoryOptions", toCategoryOptions(categoriesByGroup));

            List<TransactionSummaryDTO> transactions = transactionService.getTransactionsForBudget(budget.getId());
            model.addAttribute("transactions", transactions);

            Set<Long> categoryIdsWithTransactions = transactions.stream()
                .map(TransactionSummaryDTO::getCategoryId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
            model.addAttribute("categoryIdsWithTransactions", categoryIdsWithTransactions);

            addBudgetMetrics(model, budget, transactions);
        }

        return "home";
    }

    @GetMapping("/{month}/{year}")
    public String showBudget(@PathVariable("month") Month month,
                             @PathVariable("year") int year,
                             @RequestHeader(value = "HX-Request", required = false) String htmxRequest,
                             Model model) {
        AppUser appUser = appUserService.getAuthenticatedUser();
        Budget budget = budgetService.findByAppUserIdAndMonthAndYear(appUser.getId(), month, year);
        model.addAttribute("appUser", appUser);
        model.addAttribute("budget", budget);
        model.addAttribute("currentMonth", month + " " + year);
        model.addAttribute("currentMonthValue", month.name());
        model.addAttribute("currentYearValue", year);

        if (htmxRequest == null) {
            accountSidebarModel.populate(model);
        }

        if (budget != null) {
            Map<Long, List<BudgetCategory>> categoriesByGroup = budget.getBudgetCategories()
                .stream()
                .sorted(Comparator
                    .<BudgetCategory, Boolean>comparing(bc -> !bc.getCategory().getGroup().isDefault())
                    .thenComparing(bc -> bc.getCategory().getGroup().getName(), String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(bc -> bc.getCategory().getName(), String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.groupingBy(
                    bc -> bc.getCategory().getGroup().getId(),
                    LinkedHashMap::new,
                    Collectors.toList()
                ));
            model.addAttribute("categoriesByGroup", categoriesByGroup);
            model.addAttribute("categoryOptions", toCategoryOptions(categoriesByGroup));

            List<TransactionSummaryDTO> transactions = transactionService.getTransactionsForBudget(budget.getId());
            model.addAttribute("transactions", transactions);

            Set<Long> categoryIdsWithTransactions = transactions.stream()
                .map(TransactionSummaryDTO::getCategoryId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
            model.addAttribute("categoryIdsWithTransactions", categoryIdsWithTransactions);

            addBudgetMetrics(model, budget, transactions);
        }

        return htmxRequest != null ? "fragments/budget-plan :: budget-plan" : "home";
    }

    /** Shape expected by the shared add-transaction modal's category dropdown: group name → categories. */
    private Map<String, List<Category>> toCategoryOptions(Map<Long, List<BudgetCategory>> categoriesByGroup) {
        Map<String, List<Category>> options = new LinkedHashMap<>();
        categoriesByGroup.values().forEach(bcs -> bcs.forEach(bc -> options
            .computeIfAbsent(bc.getCategory().getGroup().getName(), name -> new ArrayList<>())
            .add(bc.getCategory())));
        return options;
    }

    @GetMapping("/accounts-sidebar")
    public String showAccountsSidebar(Model model) {
        accountSidebarModel.populate(model);
        return "fragments/accounts-sidebar :: accounts-sidebar";
    }

    private void addBudgetMetrics(Model model, Budget budget, List<TransactionSummaryDTO> transactions) {
        BigDecimal plannedIncome = BigDecimal.ZERO;
        BigDecimal plannedExpenses = BigDecimal.ZERO;
        Set<Long> expenseCategoryIds = new HashSet<>();

        for (BudgetCategory bc : budget.getBudgetCategories()) {
            if (bc.getCategory().getGroup().isDefault()) {
                plannedIncome = plannedIncome.add(bc.getAllocation());
            } else {
                plannedExpenses = plannedExpenses.add(bc.getAllocation());
                expenseCategoryIds.add(bc.getCategory().getId());
            }
        }

        BigDecimal spentSoFar = transactions.stream()
            .filter(tx -> tx.getTransactionType() == TransactionType.STANDARD)
            .filter(tx -> tx.getCategoryId() != null && expenseCategoryIds.contains(tx.getCategoryId()))
            .map(tx -> tx.getDirection() == Direction.DEBIT ? tx.getAmount() : tx.getAmount().negate())
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        int comparison = plannedIncome.compareTo(plannedExpenses);
        String planStatus;
        if (comparison > 0) {
            planStatus = "warning";
        } else if (comparison == 0) {
            planStatus = "balanced";
        } else {
            planStatus = "error";
        }

        String spentStatus = spentSoFar.compareTo(plannedExpenses) > 0 ? "warning" : "balanced";

        model.addAttribute("spentStatus", spentStatus);
        model.addAttribute("plannedIncome", plannedIncome);
        model.addAttribute("plannedExpenses", plannedExpenses);
        model.addAttribute("planDifference", plannedIncome.subtract(plannedExpenses).abs());
        model.addAttribute("planStatus", planStatus);
        model.addAttribute("spentSoFar", spentSoFar);
        model.addAttribute("canAutoAllocate", categoryService.hasFundsToAutoAllocate(budget));
        model.addAttribute("categoryFunding", computeCategoryFunding(budget, transactions));
    }

    /**
     * Funding status per expense category (keyed by category id), based on the net of transfers and
     * balance adjustments into each category within this budget. Spending (STANDARD transactions) is
     * excluded so a funded category doesn't look underfunded once money is spent from it.
     */
    private Map<Long, CategoryFunding> computeCategoryFunding(Budget budget, List<TransactionSummaryDTO> transactions) {
        Map<Long, BigDecimal> fundedByCategoryId = new HashMap<>();
        for (TransactionSummaryDTO tx : transactions) {
            if (tx.getTransactionType() == TransactionType.STANDARD || tx.getCategoryId() == null) {
                continue;
            }
            BigDecimal signedAmount = tx.getDirection() == Direction.CREDIT ? tx.getAmount() : tx.getAmount().negate();
            fundedByCategoryId.merge(tx.getCategoryId(), signedAmount, BigDecimal::add);
        }

        Map<Long, CategoryFunding> categoryFunding = new HashMap<>();
        for (BudgetCategory bc : budget.getBudgetCategories()) {
            if (bc.getCategory().getGroup().isDefault()) {
                continue;
            }
            Long categoryId = bc.getCategory().getId();
            categoryFunding.put(categoryId,
                CategoryFunding.of(bc.getAllocation(), fundedByCategoryId.getOrDefault(categoryId, BigDecimal.ZERO)));
        }
        return categoryFunding;
    }

    @PostMapping("/create/{month}/{year}")
    public String createBudget(@PathVariable("month") Month month,
                               @PathVariable("year") int year,
                               RedirectAttributes redirectAttributes) {
        AppUser appUser = appUserService.getAuthenticatedUser();

        if (budgetService.existsByAppUserAndMonthAndYear(appUser, month, year)) {
            redirectAttributes.addFlashAttribute("error",
                    "A budget for " + month + " " + year + " already exists.");
            return "redirect:/budgets/" + month + "/" + year;
        }

        budgetService.createBudget(appUser, month, year);
        redirectAttributes.addFlashAttribute("success", "Budget created successfully.");
        return "redirect:/budgets/" + month + "/" + year;
    }
}