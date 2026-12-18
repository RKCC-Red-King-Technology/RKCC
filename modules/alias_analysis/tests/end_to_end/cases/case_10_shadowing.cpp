int main() {
    int a = 10;
    int *p = &a;

    {
        int a = 20;
        int *q = &a;
    }

    return 0;
}
