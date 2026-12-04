# Functions for the amounts of money of the billing system.
package lib.money

# True if the company accepts the currency.
accepted_currency(code) if code in {"EUR", "GBP", "USD"}

# The amount in euros, with the exchange rates to the euro.
in_euros(amount, currency, rates) := amount * rates[currency]

# True if the amount is not over the limit.
within_limit(amount, limit) if amount <= limit

# The amount in cents.
cents(amount) := round(amount * 100)

# The amount with the tax rate, in cents.
with_tax(amount, rate) := cents(amount * (1 + rate))
