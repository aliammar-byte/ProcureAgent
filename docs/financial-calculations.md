# Financial calculation policy

For each line, multiply quantity by unit price, then apply the line discount, then the order discount. For tax inclusive pricing, divide the discounted amount by one plus the tax rate to obtain the net amount. For tax exclusive pricing, the discounted amount is the net amount. Round line net and tax to the currency's default minor units using half-even rounding, then sum rounded lines and add rounded shipping once. A currency with undefined minor units is rejected.

Currency conversion and tax jurisdiction rules are not implemented. Tax rates must be supplied from an authorized policy source when those features are added.
