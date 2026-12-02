float fDividend = -5.5f;
float fDivisor = 2.0f;
float fRem = fDividend % fDivisor;

double dDividend = 17.75;
double dDivisor = 3.5;
double dRem = dDividend % dDivisor;
double negZeroRem = (-0.0) % 1.0;
double infRem = 5.25 % (1.0 / 0.0);
double zeroDivRem = 5.25 % 0.0;
double nested = (dDividend + 2.25) * (dRem - 1.0) / 0.5;
