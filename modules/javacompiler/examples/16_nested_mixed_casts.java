int base = 7;
long scale = 100000L;
float weight = 0.75f;
double bias = 12.625;

double weighted = ((base * weight) + (scale % 97)) * bias;
int discrete = (int) ((weighted / 3.0) + (float) (bias % 5.0));
byte packed = (byte) (discrete + (int) weight);
double roundTrip = ((double) discrete - (double) packed) / (double) weight;
