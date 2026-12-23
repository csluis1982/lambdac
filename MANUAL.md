# The lambdac manual

lambdac compiles a small functional language, based on the **lambda calculus**, to C and to
x86-64 assembly. Sections 1 to 14 explain the language from the ground up. Each example shows the
program first and then exactly what it prints. Section 15 covers the compiler and its options.

**Contents**

1. [Running a program](#1-running-a-program)
2. [What a program looks like](#2-what-a-program-looks-like)
3. [Values: numbers, strings and functions](#3-values-numbers-strings-and-functions)
4. [Functions: `\x. ...`](#4-functions-x-)
5. [Definitions](#5-definitions)
6. [Local names: `let ... in`](#6-local-names-let--in)
7. [Choices: `if ... then ... else`](#7-choices-if--then--else)
8. [Operators](#8-operators)
9. [Built-in functions](#9-built-in-functions)
10. [Strings](#10-strings)
11. [Recursion and loops](#11-recursion-and-loops)
12. [Functions as values](#12-functions-as-values)
13. [Larger examples](#13-larger-examples)
14. [Error messages](#14-error-messages)
15. [The compiler](#15-the-compiler)
16. [Cheat sheet](#16-cheat-sheet)

---

## 1. Running a program

Save the program in a file ending in `.lmb`, then, from `~/lambda` or `~/lambda/lambdac`:

```bash
./run.sh myprogram.lmb          # compile to C and run
./run.sh myprogram.lmb all      # run the C and the assembly versions, to compare
./run.sh -e '2 + 3'             # run a one-line program
./run.sh -s myprogram.lmb       # show the generated C code instead of running it
./run.sh gui                    # open the editor window
```

In the editor window, type on the left. **F5** runs the C version, **F6** the assembly version
and **F7** runs both and checks that they print the same thing.

---

## 2. What a program looks like

A program is a list of **items** separated by semicolons `;`. An item is either:

- a **definition**, which gives a name to a value: `square = \x. x * x`
- an **expression**, which is computed and **printed**: `square 4`

```haskell
-- This is a comment. So is everything after a #.
square = \x. x * x;     -- a definition: prints nothing
square 4;               -- an expression: prints 16
square 4 + 1            # the last item needs no ';'
```

```text
16
17
```

- Each expression prints on its own line, in order.
- Line breaks and spaces don't matter: an item can span several lines, and it ends at the `;`.
- Comments start with `--` or `#` and run to the end of the line.

---

## 3. Values: numbers, strings and functions

There are three kinds of value.

| Kind | Examples | Notes |
|---|---|---|
| **Number** | `42`, `-3`, `2.5`, `1e6`, `1.5e-3` | All numbers are 64-bit floating point, like `double` in C and Java. There's no separate integer type. |
| **String** | `"hello"`, `"tab\there"` | Escapes: `\n` new line, `\t` tab, `\"` quote, `\\` backslash. |
| **Function** | `\x. x + 1` | Prints as `<function>`. |

There are no separate true and false values: a comparison gives the **number** `1` for
true and `0` for false.

```haskell
42;
2.5;
7.0;            -- whole numbers print without ".0"
1 / 3;          -- about 15 significant digits
2.5e3;
1000000 * 1000000;
"hello";
3 < 5;          -- true is 1
3 > 5;          -- false is 0
\x. x + 1
```

```text
42
2.5
7
0.333333333333333
2500
1000000000000
hello
1
0
<function>
```

---

## 4. Functions: `\x. ...`

A function is written with a backslash (standing for the Greek letter λ), its parameter, a
dot and its body:

```
\x. x * x          -- "the function that takes x and returns x * x"
```

You can also write `λx. x * x` or `\x -> x * x`. They all mean the same thing.

**Calling a function** (called *application*) is just writing the function followed by its
argument, separated by a space. There are no brackets or commas around the arguments:

| Math or Java | lambdac |
|---|---|
| `f(x)` | `f x` |
| `f(x, y)` | `f x y` |
| `f(g(x))` | `f (g x)` |

```haskell
(\x. x * x) 7;          -- apply the function directly to 7
(\x y. x - y) 10 4      -- a function of two parameters
```

```text
49
6
```

### Several parameters are really one at a time

`\x y. x - y` is shorthand for `\x. \y. x - y`: a function that takes `x` and **returns
another function** that takes `y`. This is called **currying**. It means you can give a
function fewer arguments than it has parameters, and get back a function that waits for
the rest (**partial application**):

```haskell
minus = \x y. x - y;
from10 = minus 10;      -- x is fixed to 10; still waiting for y
from10;
from10 4;               -- 10 - 4
from10 1
```

```text
<function>
6
9
```

Application groups to the left: `f a b` means `(f a) b`.

---

## 5. Definitions

`name = value` gives a name to a value at the top level of the program:

```haskell
pi = 3.14159;
area = \r. pi * r * r;
area 2
```

```text
12.56636
```

For functions there is a shorter form: put the parameters **before** the `=`. These two lines
mean exactly the same:

```
area = \r. pi * r * r;
area r = pi * r * r;
```

```haskell
add3 x y z = x + y + z;
add3 1 2 3
```

```text
6
```

**Rules for definitions:**

- Names start with a letter or `_`, and can contain letters, digits, `_` and `'` (`x'`, `fib2`, `my_name`).
- A name can be defined only once.
- A definition can use any name defined at the top level, **including itself** (recursion,
  section 11), and names defined further down. But a value must be defined *before an expression
  that is run uses it*: `f 3; f x = x + 1` fails with `'f' used before its definition`.
- You can reuse the name of a built-in function (`not`, `and`, even `add`). Your definition wins.

---

## 6. Local names: `let ... in`

`let name = value in expression` gives a name that exists only inside `expression`:

```haskell
let a = 5 in a * a;
let a = 5 in let b = 7 in a * b + 1;
let double x = x * 2 in double 21       -- let can define a function too
```

```text
25
36
42
```

Inside a definition, `let` names intermediate results:

```haskell
hyp a b = let a2 = a * a in
          let b2 = b * b in
          a2 + b2;
hyp 3 4
```

```text
25
```

A `let` **cannot call itself**. Recursive functions must be top-level definitions (section 11).

---

## 7. Choices: `if ... then ... else`

```haskell
abs x = if x < 0 then -x else x;
abs (-5);
abs 5;
sign x = if x < 0 then "negative" else if x == 0 then "zero" else "positive";
sign (-2);
sign 0;
sign 9
```

```text
5
5
negative
zero
positive
```

- `else` is **required**: every `if` must produce a value.
- **What counts as true:** the number `0` is false. **Everything else is true**, including
  every other number, every string (even `""`) and every function.
- Only the chosen branch is computed, so `if` is safe to use for stopping recursion.

Since there are no `&&`, `||` or `!` operators, you write them with `if`:

```haskell
and a b = if a then b else 0;
or  a b = if a then 1 else b;
not a   = if a then 0 else 1;
and (3 > 1) (2 > 1);
or  (3 < 1) (2 < 1);
not (1 == 2)
```

```text
1
0
1
```

---

## 8. Operators

From **lowest** to **highest** precedence (higher binds tighter):

| Level | Operators | Meaning |
|---|---|---|
| 1 (lowest) | `==` `!=` `<` `>` `<=` `>=` | comparisons, give `1` or `0` |
| 2 | `+` `-` `++` | add, subtract, join strings |
| 3 | `*` `/` `%` | multiply, divide, remainder |
| 4 | `-x` | negative |
| 5 (highest) | `f x` | function application |

Operators on the same level are computed left to right: `10 - 3 - 2` is `(10 - 3) - 2`.

```haskell
2 + 3 * 4;
(2 + 3) * 4;
10 - 3 - 2;
7 / 2;          -- real division, not integer division
7 % 2;          -- remainder
-7 % 3;         -- the remainder keeps the sign of the left number
7.5 % 2;
1 / 0;          -- dividing by zero gives infinity, not an error
2 * -3
```

```text
14
20
5
3.5
1
-1
1.5
inf
-6
```

**Watch out:**

- **Function calls bind tighter than any operator.** `square 3 + 1` is `(square 3) + 1`, which is 10, not 16.
- **Negative arguments need brackets.** `f -1` means `f - 1` (subtract 1 from `f`). Write `f (-1)`.
- **Comparisons don't chain.** `1 < x < 10` is an error. Write `and (1 < x) (x < 10)`.
- **`<` `>` `<=` `>=` work on numbers only.** `==` and `!=` work on numbers and strings.
- There is no power operator `^`. Write a function (section 11).

```haskell
square x = x * x;
square 3 + 1;
square (3 + 1);
f x = x * 10;
f (-1)
```

```text
10
16
-10
```

---

## 9. Built-in functions

Every operator also exists as a named function, and you can turn an operator into a
function by putting it in brackets: `(+)` is the same as `add`.

| Function | Same as | Example | Result |
|---|---|---|---|
| `add a b` | `a + b` | `add 2 3` | `5` |
| `sub a b` | `a - b` | `sub 10 4` | `6` |
| `mul a b` | `a * b` | `mul 3 4` | `12` |
| `div a b` | `a / b` | `div 7 2` | `3.5` |
| `mod a b` | `a % b` | `mod 7 2` | `1` |
| `eq` `neq` `lt` `gt` `le` `ge` | `==` `!=` `<` `>` `<=` `>=` | `lt 1 2` | `1` |
| `concat a b` | `a ++ b` | `concat "ab" "cd"` | `abcd` |
| `show x` | | `show 2.50` | the string `2.5` |
| `print x` | | `print 5` | prints `5` right away and returns `5` |

These are useful for partial application:

```haskell
inc = add 1;            -- the function "add 1 to something"
inc 41;
triple = (*) 3;
triple 5;
(-) 10 4;
concat "ab" "cd"
```

```text
42
15
6
abcd
```

`print` prints its argument immediately and also **returns** it. That lets you print in
the middle of a computation:

```haskell
let _ = print "computing..." in 6 * 7
```

```text
computing...
42
```

(`_` is an ordinary name, used by convention for "a value I don't need".)

---

## 10. Strings

```haskell
greet name = "Hello, " ++ name ++ "!";
greet "Ana";
"total: " ++ (2 + 3);           -- ++ turns numbers into text
"pi is about " ++ show 3.14159;
"abc" == "abc";
"abc" != "abd";
"line one\nline two"
```

```text
Hello, Ana!
total: 5
pi is about 3.14159
1
1
line one
line two
```

- `++` joins two values into a string, converting numbers to text. `show x` does the conversion on its own.
- Put brackets around arithmetic inside `++`: `"total: " ++ (2 + 3)`. Both `+` and `++` are on level 2, so without
  the brackets `"total: " ++ 2 + 3` is read as `("total: " ++ 2) + 3`, which is an error.
- Strings can be compared with `==` and `!=`, but not with `<` or `>`.

A function that repeats a string:

```haskell
repeat s n = if n == 0 then "" else s ++ repeat s (n - 1);
repeat "ab" 4;
repeat "-" 20
```

```text
abababab
--------------------
```

---

## 11. Recursion and loops

There are no `for` or `while` loops. A loop is a function that **calls itself** with a
smaller problem, plus an `if` that stops it.

```haskell
-- n! = n * (n-1) * ... * 1
fact n = if n <= 1 then 1 else n * fact (n - 1);
fact 5;
fact 10;

-- x to the power n (n a whole number >= 0)
pow x n = if n == 0 then 1 else x * pow x (n - 1);
pow 2 10;

-- sum of 1..n
sum n = if n == 0 then 0 else n + sum (n - 1);
sum 100
```

```text
120
3628800
1024
5050
```

How `fact 3` is computed:

```
fact 3 = 3 * fact 2
       = 3 * (2 * fact 1)
       = 3 * (2 * 1)
       = 6
```

### Long loops: use an accumulator

Each pending `n + ...` above waits on the stack. `sum 100` is fine, but `sum 1000000`
overflows the stack, and the program **crashes without printing anything** (exit code 139). The fix is to carry
the result along in an extra parameter (an *accumulator*), so the recursive call is the
**last thing** the function does. lambdac turns such a *tail call* into a jump, so it uses
no extra stack, like a `while` loop:

```haskell
-- like: acc = 0; while (n > 0) { acc += n; n--; } return acc;
sumAcc n acc = if n == 0 then acc else sumAcc (n - 1) (acc + n);
sumAcc 1000000 0;

factAcc n acc = if n <= 1 then acc else factAcc (n - 1) (n * acc);
factAcc 10 1
```

```text
500000500000
3628800
```

Memory is never freed while a program runs, so even a tail-recursive loop has a limit. A
million steps is fine. Around ten million, the assembly version stops with `out of memory`.

### Repeating an action

A loop that prints, using `print` and `let _ = ... in`:

```haskell
countdown n = if n == 0 then "liftoff!"
              else let _ = print n in countdown (n - 1);
countdown 3
```

```text
3
2
1
liftoff!
```

### Functions that call each other

Top-level functions can call each other in any order (*mutual recursion*):

```haskell
isEven n = if n == 0 then 1 else isOdd (n - 1);
isOdd n  = if n == 0 then 0 else isEven (n - 1);
isEven 10;
isOdd 7
```

```text
1
1
```

---

## 12. Functions as values

Functions are values like numbers: you can pass them to other functions, return them and
store them in definitions.

**Taking a function as a parameter:**

```haskell
twice f x = f (f x);
twice (\x. x + 3) 10;
twice (\s. s ++ "!") "hi"
```

```text
16
hi!!
```

**Returning a function.** The returned function remembers the values it was created with
(a *closure*):

```haskell
adder n = \x. x + n;
add10 = adder 10;
add100 = adder 100;
add10 1;
add100 1
```

```text
11
101
```

**Composing functions:**

```haskell
compose f g = \x. f (g x);
inc x = x + 1;
double x = x * 2;
compose inc double 5;       -- inc (double 5)
compose double inc 5        -- double (inc 5)
```

```text
11
12
```

**A function that works for any condition.** `count p a b` counts the numbers from `a` to `b`
for which `p` is true:

```haskell
count p a b = if a > b then 0
              else (if p a then 1 else 0) + count p (a + 1) b;
count (\x. x % 2 == 0) 1 10;      -- even numbers
count (\x. x % 3 == 0) 1 100      -- multiples of 3
```

```text
5
33
```

---

## 13. Larger examples

### Fibonacci, slow and fast

```haskell
-- tree recursion: simple but slow (each call makes two more)
fib n = if n < 2 then n else fib (n - 1) + fib (n - 2);
fib 20;

-- with two accumulators: fast
fibLoop k a b = if k == 0 then a else fibLoop (k - 1) b (a + b);
fibFast n = fibLoop n 0 1;
fibFast 50
```

```text
6765
12586269025
```

### Greatest common divisor

```haskell
gcd a b = if b == 0 then a else gcd b (a % b);
gcd 48 18;
gcd 17 5
```

```text
6
1
```

### Prime numbers

```haskell
-- is d the smallest divisor of n that is >= d?  check d, d+1, ... up to sqrt(n)
noDivisor n d = if d * d > n then 1
                else if n % d == 0 then 0
                else noDivisor n (d + 1);
isPrime n = if n < 2 then 0 else noDivisor n 2;

primesUpTo i n = if i > n then ""
                 else (if isPrime i then show i ++ " " else "") ++ primesUpTo (i + 1) n;
primesUpTo 2 50
```

```text
2 3 5 7 11 13 17 19 23 29 31 37 41 43 47 
```

### Quantifiers: "there exists" and "for all"

A *predicate* is a function that returns true (1) or false (0). These functions check a
predicate over the numbers `lo` to `hi`:

```haskell
exists p lo hi = if lo > hi then 0
                 else if p lo then 1
                 else exists p (lo + 1) hi;
not b = if b then 0 else 1;
forall p lo hi = not (exists (\n. not (p n)) lo hi);

exists (\x. x * x == 49) 0 10;      -- is there an x with x² = 49?
exists (\x. x * x == 50) 0 10;
forall (\x. x * x >= 0) 0 10;       -- is x² >= 0 for every x?
forall (\x. x < 5) 0 10
```

```text
1
0
1
0
```

The files `quantifier.lmb` and `atleast.lmb` in this folder build on this, up to "there are
at least *n* values with property F".

### Pure lambda calculus: numbers made only of functions

In the pure lambda calculus there are **only** functions: no numbers, no `if`. Numbers can
still be represented: the number *n* is the function that applies `f` *n* times
(*Church numerals*):

```haskell
zero = \f x. x;
succ = \n f x. f (n f x);           -- one more application of f
plus = \m n f x. m f (n f x);
times = \m n f. m (n f);

toInt = \n. n (\k. k + 1) 0;        -- convert to a normal number to print it

one = succ zero;
two = succ one;
three = plus one two;
toInt three;
toInt (times three three)
```

```text
3
9
```

Booleans can be built the same way: `true` picks the first of two options and `false`
picks the second.

```haskell
true  = \a b. a;
false = \a b. b;
not   = \p. p false true;
and   = \p q. p q p;
toBool = \b. b "true" "false";
toBool (and true (not false))
```

```text
true
```

See `examples/church.lmb` and `examples/combinators.lmb` for more, including recursion
without names (the Z combinator).

### Lists made of functions

```haskell
nil = \c n. n;
cons h t = \c n. c h (t c n);       -- a list is its own fold
foldr f z l = l f z;

range a b = if a > b then nil else cons a (range (a + 1) b);
sum l = foldr (+) 0 l;
map f l = \c n. l (\h t. c (f h) t) n;
showList l = foldr (\h acc. show h ++ (if acc == "" then "" else ", " ++ acc)) "" l;

xs = range 1 5;
showList xs;
showList (map (\x. x * x) xs);
sum (map (\x. x * x) xs)
```

```text
1, 2, 3, 4, 5
1, 4, 9, 16, 25
55
```

---

## 14. Error messages

**Errors found when compiling** show the line number, and nothing runs:

| Message | Usual cause | Fix |
|---|---|---|
| `expected ';' between top-level items but found ...` | Missing `;` after an item | Add the `;` |
| `expected an expression but found ';'` | Something is missing, e.g. `x = 3 +;` | Finish the expression |
| `unbound variable 'foo'` | Typo, or the name isn't defined | Check the spelling, or define it |
| `unbound variable 'f'` inside a `let` | A `let` function calling itself | Make it a top-level definition |
| `'f' is defined twice` | Two definitions with the same name | Rename one |
| `comparison operators do not chain` | `1 < x < 10` | `and (1 < x) (x < 10)` |
| `unexpected character '^'` | A symbol the language doesn't have | See section 8 for the operators |
| `expected 'else'` | `if` without `else` | Add an `else` branch |

**Errors found when running** stop the program at that point. What was printed before stays:

| Message | Usual cause | Fix |
|---|---|---|
| `arithmetic on a non-number` | `"a" + 1`, `"a" < "b"`, or `f -1` (read as `f - 1`) | Convert with the right function, or use `f (-1)` |
| `cannot apply a non-function` | Too many arguments, e.g. `(\x. x) 1 2`, or `5 3` | Check how many parameters the function has |
| `'f' used before its definition` | An expression uses `f` above the line defining it | Move the definition up |
| `program timed out after 10 s` | A loop that never stops | Check the stopping condition of the recursion |
| No output, exit code 139 | Stack overflow from very deep recursion | Use an accumulator (section 11) |
| `out of memory` | A very long loop (memory is never freed) | Do fewer steps |

---

## 15. The compiler

`./run.sh` is a shortcut for everyday use. The compiler itself is `./lambdac`, in
`~/lambda/lambdac`, and it can do more. It needs JDK 17 or newer and `gcc`, plus `nasm` for the
assembly target. The assembly target works only on 64-bit Linux (x86-64).

```
./lambdac [options] file.lmb
```

With no options, it **prints the generated C code** and doesn't run it. With no arguments at
all, it opens the editor window.

| Option | What it does |
|---|---|
| `-r`, `--run` | Build in a temporary folder and run |
| `-b`, `--build` | Build an executable you can keep |
| `-T c`, `-T nasm`, `-T all` | Choose the target: C (the default), assembly, or both |
| `-o path` | Write the generated code to a file |
| `-e 'code'` | Compile the text given instead of a file |
| `-` | Read the program from standard input |
| `--timeout 30` | Time limit for `-r`, in seconds (default 10) |
| `--keep` | Keep the temporary folder used by `-r` |
| `--tokens`, `--ast`, `--ir` | Print one internal stage and stop |
| `--gui` | Open the editor window |
| `-h`, `--help` | Show the built-in help |

### Common tasks

```bash
./lambdac -r examples/factorial.lmb                 # run it
./lambdac -T all -r examples/church.lmb             # run both versions
./lambdac -b examples/factorial.lmb                 # make the executable examples/factorial
./lambdac -o fact.c examples/factorial.lmb          # write the C code to fact.c
./lambdac -T all -o prog -b examples/factorial.lmb  # prog.c, prog.asm, prog_c, prog_nasm
echo '6 * 7' | ./lambdac -r -                       # prints 42
```

`-b` and `-o` replace existing files with the same name without asking. An executable made
with `-b` runs on its own, without Java or lambdac.

To build the generated files yourself:

```bash
gcc -std=c99 -O2 prog.c -o prog -lm
nasm -f elf64 prog.asm -o prog.o && gcc -no-pie prog.o -o prog -lm
```

### What happens inside

```
source -> tokens -> syntax tree (AST) -> IR -> C code or assembly -> executable
```

You can look at each stage. This program makes a function that remembers a value:

```
add10 = (\n. \x. x + n) 10; add10 5
```

`--ast` shows how it was parsed. Indented lines are the parts of the line above them:

```
Def add10
  App
    Lam n
      Lam x
        Prim add
          Var x
          Var n
    Num 10
Eval
  App
    Var add10
    Num 5
```

`--ir` shows the program after **closure conversion**. C has no nested functions, so each
lambda becomes a separate top-level function. The values it must remember are passed in
`env`:

```
fn0_add10(env, n) =
    closure(fn1_add10, n)

fn1_add10(env [n], x) =
    add(x, env[0:n])

main =
    add10 := apply(closure(fn0_add10), 10)
    print apply(@add10, 5)
```

This is what you would do by hand in C: a struct holding a function pointer and the
captured values.

```c
#include <stdio.h>

typedef struct Closure {
    double (*code)(struct Closure *env, double x);
    double n;                               /* the captured value */
} Closure;

double fn1(Closure *env, double x) { return x + env->n; }

int main(void) {
    Closure add10 = { fn1, 10 };
    printf("%g\n", add10.code(&add10, 5));  /* 15 */
    return 0;
}
```

In Java, the compiler does this for you when you write a lambda:

```java
import java.util.function.DoubleUnaryOperator;

public class Adder {
    static DoubleUnaryOperator adder(double n) { return x -> x + n; }

    public static void main(String[] args) {
        System.out.println(adder(10).applyAsDouble(5));  // 15.0
    }
}
```

### The editor window

The source is on the left, and it recompiles as you type. The tabs on the right show the C
code, assembly, tokens, AST and IR. The console is at the bottom.

| Key | Action |
|---|---|
| Ctrl+Enter | Compile |
| F5 / F6 / F7 | Run the C version / the assembly version / both, and compare |
| Ctrl+N / Ctrl+O / Ctrl+S | New / open / save |

**File** can also save the generated C or assembly. **Examples** loads the sample programs.

### Exit codes

Useful when you call `./lambdac -r` from a script:

| Code | Meaning |
|---|---|
| 0 | Success |
| 1 | Compile error, runtime error, or the file can't be read |
| 2 | Wrong command-line option |
| 124 | The program passed the time limit |
| 139 | The program crashed, usually from recursion that is too deep (section 11) |

### Changing the compiler

The Java source is in `src/`. `./run.sh` rebuilds `lambdac.jar` by itself when a source file
is newer. To do it by hand and then check that both targets agree on every example:

```bash
./build.sh
./test.sh
```

---

## 16. Cheat sheet

```
-- comment          # comment

name = value;                        definition
f x y = body;                        function definition  (= f = \x y. body)
expr;                                computed and printed

\x. body    λx. body    \x -> body   function
\x y. body                           = \x. \y. body
f a b                                call f with a and b  (= (f a) b)
f (g x)                              brackets group
f (-1)                               negative argument needs brackets

let x = v in body                    local name (not recursive)
let f x = v in body                  local function
if c then a else b                   0 is false, everything else is true

+ - * / %     ==  !=  <  >  <=  >=   ++ (join as text)
add sub mul div mod  eq neq lt gt le ge  concat  show  print
(+) (*) ...                          an operator as a function

42  2.5  1e6  "text\n"               values; true = 1, false = 0
```
