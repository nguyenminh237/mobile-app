/**
 * Contract 1.1.0 adds restoreGoal approved 2026-11-28; original 1.0.0 approved 2026-11-18. DTO aliases derive from openapi.generated.ts.
 * Do not hand-edit shapes here. Edit openapi.json, then npm.cmd run generate.
 * Business endpoints are planned, not running; contract freeze does not implement them.
 */
import type { components } from "./openapi.generated";
export type BudgetLimitInput = components["schemas"]["BudgetLimitInput"];
export type MonthlyBudget = components["schemas"]["MonthlyBudget"];
export type MonthlyBudgetList = components["schemas"]["MonthlyBudgetList"];
export type RecurringExpenseInput = components["schemas"]["RecurringExpenseInput"];
export type RecurringExpense = components["schemas"]["RecurringExpense"];
export type RecurringOccurrence = components["schemas"]["RecurringOccurrence"];
export type RecurringSchedule = components["schemas"]["RecurringSchedule"];
export type RecurringExpenseReceipt = components["schemas"]["RecurringExpenseReceipt"];
export type RecurringConfirmation = components["schemas"]["RecurringConfirmation"];
export type { components, paths, operations } from "./openapi.generated";

export type Id = components["schemas"]["Id"];
export type Money = components["schemas"]["Money"];
export type SignedMoney = components["schemas"]["SignedMoney"];
export type InputMoney = components["schemas"]["InputMoney"];
export type PositiveInputMoney = components["schemas"]["PositiveInputMoney"];
export type PositiveMoney = components["schemas"]["PositiveMoney"];
export type LocalDate = components["schemas"]["LocalDate"];
export type Instant = components["schemas"]["Instant"];
export type Month = components["schemas"]["Month"];
export type Version = components["schemas"]["Version"];
export type TransactionType = components["schemas"]["TransactionType"];
export type ActivityType = components["schemas"]["ActivityType"];
export type DraftActionType = components["schemas"]["DraftActionType"];
export type WalletKind = components["schemas"]["WalletKind"];
export type TransactionSource = components["schemas"]["TransactionSource"];
export type Note = components["schemas"]["Note"];
export type CategoryCode = components["schemas"]["CategoryCode"];
export type Null = components["schemas"]["Null"];
export type FieldError = components["schemas"]["FieldError"];
export type ApiError = components["schemas"]["ApiError"];
export type UserResponse = components["schemas"]["UserResponse"];
export type RegisterInput = components["schemas"]["RegisterInput"];
export type LoginInput = components["schemas"]["LoginInput"];
export type RefreshInput = components["schemas"]["RefreshInput"];
export type TokenResponse = components["schemas"]["TokenResponse"];
export type Category = components["schemas"]["Category"];
export type WalletResponse = components["schemas"]["WalletResponse"];
export type WalletInput = components["schemas"]["WalletInput"];
export type WalletUpdateInput = components["schemas"]["WalletUpdateInput"];
export type VersionInput = components["schemas"]["VersionInput"];
export type TransactionInput = components["schemas"]["TransactionInput"];
export type TransactionUpdateInput = components["schemas"]["TransactionUpdateInput"];
export type TransactionResponse = components["schemas"]["TransactionResponse"];
export type TransferInput = components["schemas"]["TransferInput"];
export type TransferResponse = components["schemas"]["TransferResponse"];
export type GoalInput = components["schemas"]["GoalInput"];
export type GoalUpdateInput = components["schemas"]["GoalUpdateInput"];
export type GoalResponse = components["schemas"]["GoalResponse"];
export type GoalEntryInput = components["schemas"]["GoalEntryInput"];
export type GoalEntryResponse = components["schemas"]["GoalEntryResponse"];
export type TransactionActivity = components["schemas"]["TransactionActivity"];
export type TransferActivity = components["schemas"]["TransferActivity"];
export type ActivityResponse = components["schemas"]["ActivityResponse"];
export type CategoryList = components["schemas"]["CategoryList"];
export type WalletList = components["schemas"]["WalletList"];
export type GoalList = components["schemas"]["GoalList"];
export type TransactionPage = components["schemas"]["TransactionPage"];
export type TransferPage = components["schemas"]["TransferPage"];
export type GoalEntryPage = components["schemas"]["GoalEntryPage"];
export type ActivityPage = components["schemas"]["ActivityPage"];
export type ExpenseCategoryTotal = components["schemas"]["ExpenseCategoryTotal"];
export type MonthSummary = components["schemas"]["MonthSummary"];
export type MonthlyReport = components["schemas"]["MonthlyReport"];
export type OverviewResponse = components["schemas"]["OverviewResponse"];
export type DraftTransaction = components["schemas"]["DraftTransaction"];
export type DraftTransfer = components["schemas"]["DraftTransfer"];
export type ReadyDraftTransaction = components["schemas"]["ReadyDraftTransaction"];
export type ReadyDraftTransfer = components["schemas"]["ReadyDraftTransfer"];
export type ReadyTransactionVoiceDraft = components["schemas"]["ReadyTransactionVoiceDraft"];
export type IncompleteTransactionVoiceDraft = components["schemas"]["IncompleteTransactionVoiceDraft"];
export type ReadyTransferVoiceDraft = components["schemas"]["ReadyTransferVoiceDraft"];
export type IncompleteTransferVoiceDraft = components["schemas"]["IncompleteTransferVoiceDraft"];
export type UnknownVoiceDraft = components["schemas"]["UnknownVoiceDraft"];
export type VoiceDraft = components["schemas"]["VoiceDraft"];
export type VoiceParseInput = components["schemas"]["VoiceParseInput"];
export type HealthResponse = components["schemas"]["HealthResponse"];

// Compatibility conveniences derived from generated types, not a second DTO source.
export type Page<T> = Omit<TransactionPage, "items"> & { items: T[] };
export type CreateWalletInput = WalletInput;
