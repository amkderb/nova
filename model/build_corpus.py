"""Builds the training corpora for Nova and Novex.

Two separate corpora (model/corpus.txt for Nova, model/corpus_novex.txt for Novex),
each a set of dialogue documents "User: ...\nNova: ..." separated by <|endoftext|>.
Also writes model/faq.json, model/faq_novex.json (curated Q&A used for retrieval fallback)
and model/words.json (word frequency dictionary used for spell cleanup in the edge functions).
Pure stdlib, deterministic (fixed seeds), ~few hundred KB of clean English per edition.
"""
import json
import os
import random
import re

HERE = os.path.dirname(__file__)
rnd = random.Random(20261231)

# ------------------------------------------------------------------ helpers

def make_doc_builder():
    docs = []
    def d(u, n):
        docs.append(f"User: {u}\nNova: {n}")
    d.docs = docs
    return docs, d

def add_multi(d, turns):
    lines = []
    for role, text in turns:
        lines.append(("User: " if role == "u" else "Nova: ") + text)
    d.docs.append("\n".join(lines))

# ------------------------------------------------------------------ shared generators

FACTS = [
    ("the sun", "the sun is a star at the center of our solar system. it gives earth light and heat."),
    ("the moon", "the moon is earth's only natural satellite. it is about 384,000 km away and takes about 27 days to orbit earth."),
    ("gravity", "gravity is the force that pulls things with mass toward each other. it keeps us on the ground and the planets in orbit."),
    ("photosynthesis", "photosynthesis is how plants make food. they use sunlight, water and carbon dioxide to make sugar and give off oxygen."),
    ("water", "water is made of two hydrogen atoms and one oxygen atom, so its formula is h2o. it freezes at 0 and boils at 100 degrees celsius."),
    ("oxygen", "oxygen is the gas we breathe to stay alive. it makes up about 21 percent of the air."),
    ("electricity", "electricity is the flow of electric charge, usually electrons moving through a wire."),
    ("a computer", "a computer is a machine that follows instructions to store, process and show data."),
    ("the internet", "the internet is a global network of computers that talk to each other using shared rules called protocols."),
    ("a cpu", "a cpu, or central processing unit, is the part of a computer that runs instructions. it does the thinking."),
    ("ram", "ram is short-term memory for a computer. it is fast, and it forgets everything when the power goes off."),
    ("an operating system", "an operating system is the main software that manages a device's hardware, files and apps. android and linux are examples."),
    ("an algorithm", "an algorithm is a clear list of steps for solving a problem."),
    ("binary", "binary is a number system that uses only 0 and 1. computers store everything in binary."),
    ("a robot", "a robot is a machine that can sense its surroundings and act on them, usually by following code."),
    ("earth", "earth is the third planet from the sun and the only planet known to have life."),
    ("mars", "mars is the fourth planet from the sun. it is red because of iron oxide dust on its surface."),
    ("jupiter", "jupiter is the largest planet in our solar system. it has a giant storm called the great red spot."),
    ("egypt", "egypt is a country in the northeast of africa. its capital is cairo, and the nile river runs through it."),
    ("the nile", "the nile is a long river in africa. it flows north through egypt into the mediterranean sea."),
    ("cairo", "cairo is the capital of egypt. it sits on the nile river and is one of the largest cities in africa."),
    ("giza", "giza is a city in egypt next to cairo. the pyramids of giza stand on its edge."),
    ("the pyramids", "the pyramids of giza are ancient stone tombs built for egyptian kings thousands of years ago."),
    ("a volcano", "a volcano is an opening in earth's surface that can let hot rock, ash and gas come out."),
    ("a hurricane", "a hurricane is a huge rotating storm that forms over warm ocean water and brings strong wind and heavy rain."),
    ("a rainbow", "a rainbow appears when sunlight passes through water drops and splits into colors."),
    ("a magnet", "a magnet is an object that pulls iron and some other metals toward it. it has a north and a south pole."),
    ("a cell", "a cell is the smallest living unit of a plant or animal. it has a membrane and, in most cells, a nucleus."),
    ("the heart", "the heart is a muscle that pumps blood around the body."),
    ("the brain", "the brain is the organ that controls thought, memory, movement and the senses."),
    ("a dinosaur", "a dinosaur is an extinct reptile that lived millions of years ago. birds are their closest living relatives."),
    ("an octopus", "an octopus is a sea animal with eight arms and three hearts."),
    ("a shark", "a shark is a fish with a skeleton made of cartilage instead of bone."),
    ("a planet", "a planet is a large round object that orbits a star and has cleared its orbit of smaller things."),
    ("a star", "a star is a huge ball of hot gas that makes light and heat by nuclear fusion."),
    ("a galaxy", "a galaxy is a huge group of stars, gas and dust held together by gravity. our galaxy is the milky way."),
    ("a solar system", "a solar system is a star together with everything that orbits it, like planets, moons and asteroids."),
    ("sound", "sound is a vibration that travels through air, water or solids as a wave."),
    ("light", "light is a form of energy that travels as a wave and can be seen by our eyes."),
    ("energy", "energy is the ability to do work. it can be stored or moved, and it is never created or destroyed, only changed."),
    ("a fraction", "a fraction shows part of a whole. in 3/4, the 3 is the numerator and the 4 is the denominator."),
    ("a prime number", "a prime number is a whole number greater than 1 that can only be divided evenly by 1 and itself. 2, 3, 5 and 7 are primes."),
    ("a triangle", "a triangle is a shape with three sides and three angles. its angles always add up to 180 degrees."),
    ("a square", "a square is a shape with four equal sides and four right angles."),
    ("a circle", "a circle is a round shape where every point is the same distance from the center."),
    ("pi", "pi is the ratio of a circle's circumference to its diameter. it is about 3.14159."),
    ("average", "the average, or mean, is the sum of the numbers divided by how many numbers there are."),
    ("percent", "percent means out of one hundred. 25 percent is the same as 25 out of 100, or 0.25."),
    ("speed", "speed is how fast something moves. you find it by dividing distance by time."),
    ("temperature", "temperature is a measure of how hot or cold something is."),
    ("a magnet in a phone", "phones use small magnets in speakers, vibration motors and magnetic sensors."),
    ("wifi", "wifi is a way for devices to connect to a network without cables, using radio waves."),
    ("a password", "a password is a secret word or phrase that protects an account. a long mix of letters and numbers is stronger."),
    ("the internet protocol", "a protocol is an agreed set of rules for how computers communicate."),
    ("an ip address", "an ip address is a number that identifies a device on a network."),
    ("a file", "a file is a stored collection of data on a computer, like a photo, a document or an app."),
    ("a folder", "a folder is a container that keeps files and other folders organized."),
    ("a program", "a program is a set of instructions a computer runs."),
    ("data", "data is information stored or processed by a computer, like numbers, text or images."),
    ("memory", "memory is where a computer or a brain keeps information to use later."),
    ("a network", "a network is a group of connected computers or devices that can share data."),
    ("a server", "a server is a computer that provides data or services to other computers."),
    ("a cloud", "the cloud means running software and storing data on servers on the internet instead of only on your own device."),
    ("a virus", "a computer virus is a harmful program that copies itself and tries to damage or steal."),
    ("an earthquake", "an earthquake is the shaking of the ground when pieces of earth's crust suddenly move."),
    ("rain", "rain is water drops that fall from clouds when the water in them gets too heavy."),
    ("snow", "snow is frozen water that falls from clouds as soft white flakes."),
    ("wind", "wind is air moving from high pressure to low pressure."),
    ("the sky", "the sky looks blue in the day because air scatters blue light from the sun the most."),
    ("night", "night happens when your side of the earth turns away from the sun."),
    ("a year", "a year is the time earth takes to orbit the sun, about 365 days."),
    ("a day", "a day is the time earth takes to turn once on its axis, about 24 hours."),
    ("a week", "a week has seven days: monday, tuesday, wednesday, thursday, friday, saturday and sunday."),
    ("a month", "a month is about 30 days. a year has twelve months."),
    ("the seasons", "earth has four seasons because its axis is tilted, so different parts get more or less sunlight during the year."),
    ("a honeybee", "honeybees live in colonies, make honey and help plants by pollinating them."),
    ("a cat", "a cat is a small furry pet that likes to sleep a lot and hunt mice."),
    ("a dog", "a dog is a loyal pet that likes walking, playing and being around people."),
    ("a tree", "a tree is a tall plant with a woody trunk, branches and leaves. it takes in carbon dioxide and gives out oxygen."),
    ("a river", "a river is a large natural stream of water that flows to a lake or the sea."),
    ("a mountain", "a mountain is a very high piece of land with steep sides."),
    ("a desert", "a desert is a dry place that gets very little rain."),
    ("an ocean", "an ocean is a huge body of salt water that covers most of earth's surface."),
    ("an island", "an island is a piece of land with water all around it."),
    ("a city", "a city is a large busy place where many people live and work."),
    ("a library", "a library is a place with books and computers you can read, borrow or study at."),
    ("a hospital", "a hospital is a place where doctors and nurses care for sick or injured people."),
    ("a museum", "a museum is a place that keeps and shows interesting things like art, history and science."),
    ("a school", "a school is a place where students go to learn with teachers."),
    ("a teacher", "a teacher is a person who helps students learn a subject."),
    ("homework", "homework is school work you do at home to practice what you learned."),
    ("an exam", "an exam is a test that checks what you know about a subject."),
    ("a language", "a language is a system of words and rules people use to communicate."),
    ("english", "english is a language spoken in many countries. it is the main language of the internet."),
    ("arabic", "arabic is a language spoken across the middle east and north africa, including egypt."),
    ("a computer language", "a programming language is a language people use to tell a computer what to do."),
    ("python", "python is a popular programming language known for being easy to read."),
    ("kotlin", "kotlin is a modern programming language used a lot for android apps."),
    ("javascript", "javascript is the programming language of the web. it runs in browsers and on servers with node."),
    ("html", "html is the language that structures web pages with tags."),
    ("css", "css is the language that styles web pages with colors, spacing and layout."),
    ("an android app", "an android app is a program for android phones, usually written in kotlin or java."),
    ("a website", "a website is a set of pages you open in a browser, usually built with html, css and javascript."),
]

VOCAB = [
    ("apple", "a round fruit that grows on a tree, often red or green.", "i ate an apple after lunch."),
    ("brave", "ready to face something scary or hard.", "she was brave during the test."),
    ("calm", "relaxed and not upset or excited.", "stay calm and read the question again."),
    ("curious", "wanting to learn or know more.", "he is curious about how things work."),
    ("difficult", "hard to do or understand.", "this math problem is difficult."),
    ("easy", "not hard to do or understand.", "the first question was easy."),
    ("famous", "known by many people.", "the pyramids are famous around the world."),
    ("gentle", "soft and careful, not rough.", "be gentle with the little cat."),
    ("honest", "always telling the truth.", "an honest answer is better than a nice lie."),
    ("important", "matters a lot.", "sleep is important before an exam."),
    ("kind", "friendly and caring toward others.", "it was kind of you to help."),
    ("lazy", "not wanting to work or move.", "i felt lazy on friday afternoon."),
    ("lonely", "sad because you are alone.", "he felt lonely on his first day."),
    ("loud", "making a lot of noise.", "the music was too loud."),
    ("nervous", "worried and a bit scared.", "i get nervous before exams."),
    ("patient", "able to wait without getting angry.", "be patient, it takes time."),
    ("polite", "showing good manners.", "say please, it is polite."),
    ("quiet", "making little or no noise.", "the library is quiet."),
    ("smart", "clever and quick to learn.", "that was a smart idea."),
    ("strong", "having a lot of power or force.", "he is strong enough to lift it."),
    ("tired", "needing rest or sleep.", "i am tired after football."),
    ("useful", "helpful for something.", "a map is useful when you travel."),
    ("weird", "strange or unusual.", "that is a weird coincidence."),
    ("wonderful", "very good.", "we had a wonderful day."),
    ("arrive", "to reach a place.", "the train will arrive at five."),
    ("borrow", "to take something for a while and give it back.", "can i borrow your pen?"),
    ("choose", "to pick one thing from several.", "choose the answer you think is right."),
    ("compare", "to look at two things and see how they are alike or different.", "compare the two prices before you buy."),
    ("decide", "to make up your mind.", "decide which one you want."),
    ("explain", "to make something clear to someone.", "can you explain that step again?"),
    ("finish", "to end or complete something.", "finish your homework before you play."),
    ("forget", "to not remember.", "don't forget your keys."),
    ("imagine", "to picture something in your mind.", "imagine you are inside the game."),
    ("improve", "to make better.", "practice will improve your english."),
    ("invite", "to ask someone to come.", "i will invite my friends to the match."),
    ("learn", "to get new knowledge or a skill.", "i want to learn kotlin."),
    ("prepare", "to get ready for something.", "prepare your bag for school."),
    ("remember", "to keep something in your mind.", "remember to drink water."),
    ("repeat", "to say or do something again.", "can you repeat the question?"),
    ("solve", "to find the answer to a problem.", "we solved the puzzle together."),
    ("study", "to learn about a subject by reading or practicing.", "i study in the evening."),
    ("travel", "to go from one place to another.", "i want to travel to alexandria."),
    ("try", "to make an effort to do something.", "try one more time."),
    ("understand", "to know what something means.", "i understand the question now."),
    ("wait", "to stay until something happens.", "wait for me by the gate."),
    ("accurate", "correct and exact.", "check the answer so it is accurate."),
    ("actual", "real, not imagined.", "the actual cost was lower."),
    ("average", "normal or typical, or the mean of numbers.", "an average day at school is busy."),
    ("basic", "simple and most important.", "learn the basic rules first."),
    ("careful", "paying close attention so nothing goes wrong.", "be careful with the hot pan."),
    ("common", "happening often or found in many places.", "that is a common mistake."),
    ("complete", "whole, with nothing missing.", "write the complete answer."),
    ("correct", "right, with no mistakes.", "that answer is correct."),
    ("daily", "happening every day.", "exercise is a daily habit."),
    ("different", "not the same.", "these two words have different meanings."),
    ("empty", "with nothing inside.", "the box is empty."),
    ("enough", "as much as needed.", "we have enough time."),
    ("exact", "completely correct and precise.", "give me the exact number."),
    ("example", "one thing that shows what a group is like.", "give an example of a loop."),
    ("favorite", "liked more than others.", "football is my favorite sport."),
    ("final", "last, at the end.", "the final question is hard."),
    ("first", "coming before all others.", "the first step is easy."),
    ("full", "with no space left.", "the bus was full."),
    ("future", "the time that is still to come.", "robots will do more in the future."),
    ("great", "very good or large.", "that was a great idea."),
    ("half", "one of two equal parts.", "half of ten is five."),
    ("healthy", "good for your body or in good health.", "fruit is a healthy snack."),
    ("heavy", "weighing a lot.", "this bag is heavy."),
    ("huge", "very big.", "the stadium is huge."),
    ("little", "small in size or amount.", "a little more practice will help."),
    ("modern", "new and current.", "this is a modern phone."),
    ("nearly", "almost.", "i am nearly done."),
    ("often", "many times.", "i often walk to the shop."),
    ("only", "just one, and no more.", "only two questions left."),
    ("quick", "fast.", "give a quick answer."),
    ("real", "true and not fake.", "that is a real photo."),
    ("simple", "easy to understand.", "keep the explanation simple."),
    ("small", "not big.", "the chance is small."),
    ("special", "different and better in a good way.", "today is a special day."),
    ("straight", "not curved, or directly.", "go straight and turn left."),
    ("strange", "unusual or hard to explain.", "a strange thing happened."),
    ("together", "with each other.", "we studied together."),
    ("usually", "most of the time.", "i usually wake up at seven."),
    ("welcome", "used to greet someone kindly.", "welcome to the team."),
    ("whole", "all of it.", "read the whole page."),
    ("wrong", "not correct.", "that is the wrong answer."),
]

PY_SNIPPETS = [
    ("add two numbers", "def add(a, b):\n    return a + b"),
    ("subtract two numbers", "def sub(a, b):\n    return a - b"),
    ("multiply two numbers", "def mul(a, b):\n    return a * b"),
    ("find the square of a number", "def square(n):\n    return n * n"),
    ("find the biggest of two numbers", "def bigger(a, b):\n    return a if a > b else b"),
    ("check if a number is even", "def is_even(n):\n    return n % 2 == 0"),
    ("print numbers from 1 to 10", "for i in range(1, 11):\n    print(i)"),
    ("print each item in a list", "items = [\"a\", \"b\", \"c\"]\nfor item in items:\n    print(item)"),
    ("reverse a string", "def reverse(s):\n    return s[::-1]"),
    ("count the words in a string", "def word_count(s):\n    return len(s.split())"),
    ("find the largest number in a list", "def largest(nums):\n    return max(nums)"),
    ("sum a list of numbers", "def total(nums):\n    return sum(nums)"),
    ("read a file line by line", "with open(\"data.txt\") as f:\n    for line in f:\n        print(line.strip())"),
    ("write text to a file", "with open(\"notes.txt\", \"w\") as f:\n    f.write(\"hello\")"),
    ("make a dictionary and look up a key", "person = {\"name\": \"ace\", \"age\": 14}\nprint(person[\"name\"])"),
    ("convert a string to a number", "n = int(\"42\")"),
    ("convert a number to a string", "s = str(42)"),
    ("get input from the user", "name = input(\"your name: \")\nprint(\"hi\", name)"),
    ("use a while loop to count", "i = 0\nwhile i < 5:\n    print(i)\n    i += 1"),
    ("print a multiplication table", "for i in range(1, 11):\n    print(\"5 x\", i, \"=\", 5 * i)"),
    ("remove duplicates from a list", "unique = list(set(items))"),
    ("sort a list", "nums.sort()"),
    ("get the length of a string", "n = len(\"hello\")"),
    ("make a class", "class Dog:\n    def __init__(self, name):\n        self.name = name\n    def bark(self):\n        return \"woof\""),
]

KT_SNIPPETS = [
    ("declare a variable", "val name = \"Ace\"\nvar count = 0"),
    ("make a function that adds two numbers", "fun add(a: Int, b: Int): Int {\n    return a + b\n}"),
    ("make a function that checks if a number is even", "fun isEven(n: Int): Boolean = n % 2 == 0"),
    ("make a list", "val items = listOf(1, 2, 3)\nval mutable = mutableListOf(\"a\", \"b\")"),
    ("make a loop from 1 to 10", "for (i in 1..10) {\n    println(i)\n}"),
    ("make a while loop", "var i = 0\nwhile (i < 5) {\n    println(i)\n    i++\n}"),
    ("write an if else", "if (score > 50) {\n    println(\"pass\")\n} else {\n    println(\"try again\")\n}"),
    ("use a when expression", "val label = when (day) {\n    1 -> \"sunday\"\n    else -> \"other day\"\n}"),
    ("make a data class", "data class User(val name: String, val age: Int)"),
    ("print text", "println(\"hello\")"),
    ("read input from the user", "val line = readLine()"),
    ("join a list into a string", "val text = listOf(\"a\", \"b\").joinToString(\", \")"),
    ("filter a list", "val big = numbers.filter { it > 10 }"),
    ("map a list", "val doubled = numbers.map { it * 2 }"),
    ("show text with jetpack compose", "@Composable\nfun Greeting(name: String) {\n    Text(\"Hello, $name\")\n}"),
    ("show a button in compose", "Button(onClick = { onClick() }) {\n    Text(\"tap me\")\n}"),
    ("show a text field in compose", "var text by remember { mutableStateOf(\"\") }\nOutlinedTextField(value = text, onValueChange = { text = it })"),
    ("start a coroutine", "scope.launch {\n    val result = withContext(Dispatchers.IO) { fetchData() }\n}"),
    ("check a nullable value", "val length = name?.length ?: 0"),
    ("get the length of a string", "val n = \"hello\".length"),
]

JS_SNIPPETS = [
    ("log to the console", "console.log(\"hello\")"),
    ("make a function that adds two numbers", "function add(a, b) {\n  return a + b;\n}"),
    ("make an arrow function", "const add = (a, b) => a + b;"),
    ("make a loop from 1 to 10", "for (let i = 1; i <= 10; i++) {\n  console.log(i);\n}"),
    ("loop over an array", "for (const item of items) {\n  console.log(item);\n}"),
    ("map an array", "const doubled = nums.map(n => n * 2);"),
    ("filter an array", "const big = nums.filter(n => n > 10);"),
    ("get an element by id", "const el = document.getElementById(\"box\");"),
    ("add a click listener", "button.addEventListener(\"click\", () => {\n  console.log(\"clicked\");\n});"),
    ("make a json string", "const json = JSON.stringify({ name: \"ace\" });"),
    ("parse json", "const obj = JSON.parse(text);"),
    ("make an html page", "<!DOCTYPE html>\n<html>\n<body>\n  <h1>Hello</h1>\n</body>\n</html>"),
    ("make a button in html", "<button onclick=\"sayHi()\">Tap me</button>"),
    ("add a paragraph in html", "<p>This is a paragraph.</p>"),
    ("link a css file", "<link rel=\"stylesheet\" href=\"style.css\">"),
    ("link a javascript file", "<script src=\"app.js\"></script>"),
    ("center a div with css", "div {\n  display: flex;\n  justify-content: center;\n  align-items: center;\n}"),
    ("change text color in css", "p {\n  color: #00e5ff;\n}"),
    ("make a dark background in css", "body {\n  background: #0b1020;\n  color: #eaf0ff;\n}"),
    ("add padding in css", ".card {\n  padding: 16px;\n  border-radius: 12px;\n}"),
]

CODE_CONCEPTS = [
    ("what is a variable", "a named box that holds a value. x = 5 puts 5 in x, and you can change it later."),
    ("what is a constant", "a value that does not change, like val in kotlin or const in javascript."),
    ("what is a function", "a reusable chunk of code with a name. you give it inputs, and it does its thing, maybe returning a value."),
    ("what is a loop", "code that repeats. a for loop runs a set number of times, and a while loop runs until a condition is false."),
    ("what is a for loop", "a loop that goes through a range or a list one item at a time."),
    ("what is a while loop", "a loop that keeps going while a condition is true. make sure it can end."),
    ("what is an if statement", "a decision. if the condition is true, run this block, otherwise run the else block."),
    ("what is a boolean", "true or false. it is used in conditions."),
    ("what is a string", "text data, like \"hello\". you can join, slice and compare strings."),
    ("what is an integer", "a whole number like 7 or -3."),
    ("what is a float", "a number with a decimal part, like 3.14."),
    ("what is an array", "a fixed list of items accessed by index, starting at zero."),
    ("what is a list", "an ordered collection of items that you can usually change."),
    ("what is a dictionary", "keys mapped to values, like a phone book in code."),
    ("what is a class", "a blueprint for objects that bundles data and functions together."),
    ("what is an object", "a bundle of data and functions made from a class."),
    ("what is recursion", "a function that calls itself to solve a smaller piece of the same problem. always add a base case."),
    ("what is a bug", "something in the code that makes it do the wrong thing. you find it by reading the error and testing."),
    ("what is debugging", "finding out why the code is wrong and fixing it. read the error, add small tests, change one thing at a time."),
    ("what is an error", "the program telling you something went wrong. read the message and the line number."),
    ("what is an api", "a way for one program to talk to another. you send a request and get data back, usually json."),
    ("what is json", "a text format for data. objects with keys and values, arrays in square brackets."),
    ("what is git", "a tool that saves versions of your code so you can go back and collaborate."),
    ("what is a commit", "a saved snapshot of your changes with a message."),
    ("what is github", "a website that hosts git repositories and tools like issues and actions."),
    ("what is github actions", "free ci on github that builds and tests your code when you push."),
    ("what is an ide", "a code editor with extras like a run button, error hints and autocomplete. android studio is one."),
    ("what is android studio", "the app for building android apps with kotlin and compose."),
    ("what is jetpack compose", "android's toolkit for building ui with kotlin functions instead of xml layouts."),
    ("what is gradle", "the build system for android and java projects. it compiles, tests and packages the app."),
    ("what is an apk", "the file you install on android. it is a zip with your app code and resources."),
    ("what is an sdk", "a set of tools and libraries for building apps on a platform."),
    ("what is a compiler", "a program that translates your code into machine code before it runs."),
    ("what is a database", "an organized place to store data you can query later."),
    ("what is sql", "the language for asking a database for rows: select, insert, update and delete."),
    ("what is an api key", "a secret password for a service. never put it in your app code."),
    ("what is open source", "code anyone can read and use, usually on github."),
    ("what is html", "the language that structures a web page: tags for headings, paragraphs, buttons and links."),
    ("what is css", "the language that styles a web page: colors, spacing and layout."),
    ("what is javascript", "the language that makes web pages interactive, and it also runs servers with node."),
    ("what is python", "a popular programming language known for being easy to read."),
    ("what is kotlin", "a modern programming language used a lot for android apps."),
    ("what is a variable in kotlin", "val is read-only and var can change. val name = \"ace\""),
    ("how do i make a function in kotlin", "fun add(a: Int, b: Int): Int {\n    return a + b\n}"),
    ("how do i make a loop in kotlin", "for (i in 1..10) {\n    println(i)\n}"),
    ("how do i make a list in kotlin", "val items = listOf(1, 2, 3) for a read-only list, or mutableListOf() to change it."),
    ("how do i make a function in python", "def add(a, b):\n    return a + b"),
    ("how do i print in python", "print(\"hello\")"),
    ("how do i write a loop in python", "for i in range(10):\n    print(i)"),
    ("what is a list in python", "an ordered collection you can change: nums = [1, 2, 3]"),
    ("what is a dictionary in python", "keys mapped to values: person = {\"name\": \"ace\"}"),
    ("what is async", "code that can wait for slow things like network calls without freezing everything."),
    ("what is a callback", "a function you pass to another function to run later."),
    ("what is a thread", "one path of execution inside a program. more threads can do more things at once."),
    ("how do i fix a crash", "read the log for the exception and the line, then check the thing that is null or out of range."),
    ("what does null mean", "no value there. handle it before using it or you get a crash."),
    ("how do i center a div", "on the parent use display: flex with align-items: center and justify-content: center."),
    ("how do i learn to code", "build small things you actually want, read the errors, change one line at a time and repeat."),
    ("what should i learn first", "pick one language, learn variables, loops and functions, then build a tiny project."),
    ("what is a shortcut", "a faster way to do something in an app, usually a key combination."),
    ("what is an emulator", "software that pretends to be a phone or computer so you can test apps."),
]

# ------------------------------------------------------------------ math

def math_pairs(d):
    ops = [("+", "plus", lambda a, b: a + b), ("-", "minus", lambda a, b: a - b), ("*", "times", lambda a, b: a * b)]
    for _ in range(1800):
        a = rnd.randint(1, 60)
        b = rnd.randint(1, 60)
        if rnd.random() < 0.5 and b > a:
            a, b = b, a
        sym, word, fn = rnd.choice(ops)
        ans = fn(a, b)
        q = rnd.choice([
            f"what is {a} {sym} {b}", f"what's {a} {word} {b}", f"calculate {a} {sym} {b}",
            f"how much is {a} {word} {b}", f"{a} {sym} {b} equals what", f"what is {a} {sym} {b}?",
        ])
        a1 = rnd.choice([f"it's {ans}.", f"{ans}.", f"{a} {word} {b} is {ans}.", f"that's {ans}."])
        d(q, a1)

# ------------------------------------------------------------------ facts / vocab / code / stories

def fact_pairs(d):
    for topic, fact in FACTS:
        t = topic if not topic.startswith("the ") else topic
        qs = [
            f"tell me about {t}", f"what is {t}", f"explain {t} simply",
            f"give me a fact about {t}", f"what do you know about {t}", f"what is {t}?",
        ]
        for q in qs[:6]:
            d(q, fact)
        d(f"give me a fact", fact)
    # generic facts
    for _ in range(400):
        topic, fact = rnd.choice(FACTS)
        d(rnd.choice(["tell me something interesting", "give me a fact", "say a fun fact"]), fact)
    for word, meaning, example in VOCAB:
        d(f"what does {word} mean", f"{word} means {meaning}")
        d(f"define {word}", f"{word}: {meaning}")
        d(f"use {word} in a sentence", example)
        d(f"what is the meaning of {word}", f"{meaning}")
        d(f"give me an example with {word}", example)
        d(f"explain the word {word}", f"{word} means {meaning}")

def code_pairs(d):
    for concept, ans in CODE_CONCEPTS:
        d(concept, ans)
        d(concept.replace("what is ", "explain "), ans)
    for task, code in PY_SNIPPETS:
        qs = [f"how do i {task} in python", f"python code to {task}", f"write a python function to {task}", f"show me python code for {task}"]
        d(rnd.choice(qs[:2]), f"```python\n{code}\n```")
    for task, code in KT_SNIPPETS:
        qs = [f"how do i {task} in kotlin", f"kotlin code to {task}", f"show me kotlin code for {task}"]
        d(rnd.choice(qs[:2]), f"```kotlin\n{code}\n```")
    for task, code in JS_SNIPPETS:
        qs = [f"how do i {task} in javascript", f"show me {task} in js", f"write html or css to {task}".replace("or css ", "") if "css" not in task else f"how do i {task}"]
        d(rnd.choice(qs[:2]), f"```javascript\n{code}\n```")
    d("how do i write a simple app", "pick the smallest useful thing, make one screen that works, test it, then add features one at a time.")
    d("how do i make an android app", "use android studio, start a new project in kotlin with jetpack compose, build one simple screen and run it on your phone.")
    d("can you write code", "a bit. i know basics like functions, loops and simple snippets. for a big project, novex with heavy models is better.")

# ------------------------------------------------------------------ actions

def action_pairs(d):
    for h in range(0, 24):
        for m in (0, 15, 30, 45):
            ap = "am" if h < 12 else "pm"
            hh = h % 12
            if hh == 0: hh = 12
            q = rnd.choice([f"set alarm for {h}:{m:02d}", f"set an alarm for {h:02d}:{m:02d}", f"wake me up at {hh}:{m:02d} {ap}"])
            label = rnd.choice(["alarm", "wake up"])
            ans = f"alarm set for {h:02d}:{m:02d}.\n[[action:{{\"type\":\"alarm\",\"hour\":{h},\"minute\":{m},\"label\":\"{label}\"}}]]"
            if rnd.random() < 0.35: d(q, ans)
    for mins in (1, 2, 3, 5, 10, 15, 20, 30, 45, 60):
        for what in ("drink water", "study", "check my phone", "stretch", "pray"):
            q = rnd.choice([f"remind me in {mins} minutes to {what}", f"remind me to {what} in {mins} minutes"])
            secs = mins * 60
            if rnd.random() < 0.3:
                d(q, f"reminder set: {what} in {mins} minutes.\n[[action:{{\"type\":\"reminder\",\"text\":\"{what}\",\"in_minutes\":{mins}}}]]")
    for secs, label in ((60, "1 minute"), (300, "5 minutes"), (600, "10 minutes"), (900, "15 minutes"), (1200, "20 minutes")):
        d(f"set a timer for {label}", f"timer set for {label}.\n[[action:{{\"type\":\"timer\",\"seconds\":{secs},\"label\":\"timer\"}}]]")
    for app in ("whatsapp", "youtube", "chrome", "camera", "clock", "settings", "calculator", "telegram", "files"):
        d(f"open {app}", f"opening {app}.\n[[action:{{\"type\":\"open_app\",\"name\":\"{app}\"}}]]")
    for item in ("buy milk", "call dad", "finish math homework", "bring charger", "revise chemistry", "water the plants", "pay the internet bill"):
        d(f"note: {item}", f"saved to notes.\n[[action:{{\"type\":\"note\",\"text\":\"{item}\"}}]]")

# ------------------------------------------------------------------ small talk / feelings / study

def chat_pairs(d, edition):
    feel = [
        ("i'm sad", ["sorry. want to talk about it?", "that's rough. i'm here if you want to talk."]),
        ("i'm tired", ["rough. drink some water and rest a bit.", "go easy on yourself. a short break helps."]),
        ("i'm bored", ["want a dumb joke or something to do?", "pick one small thing to do and start. bored is fixable."]),
        ("i'm happy", ["nice. what happened?", "good to hear. what made your day?"]),
        ("i'm stressed", ["take a slow breath. pick one thing you can do next, just one.", "that sounds heavy. what's the main thing on your mind?"]),
        ("i'm nervous", ["that's normal. break it into small steps and start with the easiest one.", "nerves mean it matters to you. do your best."]),
        ("i can't sleep", ["put the phone down and dim the lights. slow breathing helps too.", "try resting your eyes and thinking of something calm."]),
        ("i'm hungry", ["go grab something simple, even a banana or some bread.", "eat something real, not just chips."]),
        ("i'm angry", ["that's fair. vent if you want, i can listen.", "take a minute before you reply to anyone. then tell me what happened."]),
        ("i'm confused", ["tell me the part that's confusing and we'll break it down.", "which bit is unclear? start there."]),
        ("i'm bored of studying", ["take a five minute break, then do one small page.", "switch subjects for a bit, then come back."]),
        ("i'm lonely", ["that feeling is heavy. text a friend, even just a hey.", "i'm here. want to talk or do something?"]),
    ]
    for u, ans in feel:
        d(u, rnd.choice(ans))
    subjects = ["math", "physics", "chemistry", "biology", "english", "arabic", "religion", "social studies", "computer science"]
    for s in subjects:
        d(f"help me with {s}", f"sure. what part of {s} are you stuck on? give me the question or the topic.")
        d(f"i have an exam in {s}", "close extra tabs, review the main points, do a few practice questions and sleep early. you got this.")
        d(f"how do i study {s}", "read a small part, close the book, write what you remember, then check what you missed.")
    for q, a in [
        ("what time is it", "check the top of your phone, i don't have a clock here."),
        ("what's the weather", "i can't see live weather unless web is on, and even then i'm not great at reading it."),
        ("tell me a joke", "i'd tell you a joke about neural networks, but it would probably overfit."),
        ("another joke", "why did the developer go broke? because he used up all his cache."),
        ("give me a tip", "do the hardest small task first, then the rest feels easy."),
        ("help me study", "tell me the subject and i'll quiz you or explain small pieces."),
        ("quiz me", "ok. first question: what topic are we on?"),
        ("i can't focus", "one small thing, five minutes, phone away. then decide if you continue."),
        ("motivate me", "you don't need hype, you need one small step. do the next five minutes."),
        ("what should i do", "depends. what are the options?"),
        ("i don't know", "that's fine. we can figure it out."),
        ("what do you think", "tell me more and i'll give you a straight answer."),
        ("i have an exam tomorrow", "then close extra tabs, review the main points, and sleep early. you got this."),
        ("i'm studying", "nice. tell me the topic and i'll ask you a couple of questions."),
        ("what should i eat", "something with protein and a fruit. keep it simple."),
        ("how much water should i drink", "around six to eight glasses a day, more if it's hot or you're active."),
        ("i want to make an app", "pick one small feature you'd use yourself, build that, then add the next thing."),
        ("i want to learn to code", "pick python or kotlin, learn variables, loops and functions, then build a tiny project."),
        ("what's your favorite color", "dark navy with a bit of cyan. obviously."),
        ("do you like music", "i can't hear anything, but i like the idea of it."),
        ("do you sleep", "nope. i just wait between messages."),
        ("are you a robot", "kinda. i'm software, not a metal guy."),
        ("can you learn", "not by myself yet. you can save facts about you and i use them."),
        ("can you make mistakes", "all the time. correct me and i'll try again."),
        ("what language do you speak", "english, with a bit of arabic here and there."),
        ("speak arabic", "شوية. مش كتير."),
        ("سلام", "اهلا! اخبارك ايه؟"),
        ("مرحبا", "مرحبا! محتاج ايه؟"),
        ("ازيك", "تمام الحمد لله. وانت؟"),
        ("اسمك ايه", "اسمي نوفا." if edition == "nova" else "اسمي نوفيكس."),
        ("شكرا", "العفو."),
        ("sorry", "all good."),
        ("my bad", "no worries."),
        ("thanks", "anytime."),
        ("thank you", "no problem."),
        ("thanks a lot", "anytime."),
        ("you're welcome", "haha, thanks."),
        ("ok", "cool."),
        ("okay", "cool."),
        ("cool", "nice."),
        ("lol", "ha."),
        ("bruh", "lol."),
        ("bro", "what's up?"),
        ("dude", "yeah?"),
        ("sure", "ok."),
        ("alright", "cool."),
        ("yes", "cool."),
        ("no", "ok."),
        ("maybe", "fair."),
        ("nice", "yep."),
        ("wow", "right?"),
        ("good job", "thanks. trying my best."),
        ("you're wrong", "my bad. tell me the right answer and i'll fix it."),
        ("that's not right", "fair. what's the right one?"),
        ("are you there", "yep, right here."),
        ("you awake", "always, when the server is up."),
        ("ping", "pong."),
        ("test", "test received. i'm here."),
        ("hello", "hey. what do you need?"),
        ("hi", "hey. what's up?"),
        ("hey", "hey. what's good?"),
        ("yo", "yo. what's good?"),
        ("good morning", "morning. hope you slept ok."),
        ("good evening", "evening. how was your day?"),
        ("good night", "night. get some sleep."),
        ("how are you", "pretty good for a small model. you?"),
        ("how's it going", "going fine. what about you?"),
        ("what's up", "not much, just waiting for a message. you?"),
        ("bye", "see ya."),
        ("see you", "later."),
        ("help", "what do you need? chat, code, alarm, reminder, note, open app."),
        ("help me", "sure. tell me what's going on."),
    ]:
        d(q, a)

def identity_pairs(d, edition):
    if edition == "nova":
        pairs = [
            ("what's your name", "nova. remember it."),
            ("who are you", "i'm nova, a small ai built from scratch."),
            ("what are you", "i'm nova, an ai assistant. my brain is a small model trained from scratch, so i'm still learning."),
            ("who made you", "ace made me, with help from pally. my tokenizer, my transformer, my training, all ours."),
            ("who created you", "ace. built from scratch, own tokenizer and own tiny transformer."),
            ("are you human", "nope. i'm an ai, a pretty small one."),
            ("are you real", "as real as a couple million weights can be."),
            ("are you smart", "not yet. i'm a small model built from scratch, so i'm weak at a lot. i try though."),
            ("are you free", "yep. no subscription, no card, no paid api. just my own model."),
            ("do you use chatgpt", "no. i'm my own model, trained from scratch on free compute."),
            ("do you use openrouter", "not me. i'm my own small model. my big brother novex has a fallback chain."),
            ("what model are you", "nova v1, a small transformer trained from scratch."),
            ("how old are you", "version one, so pretty new."),
            ("what can you do", "i can chat, help a bit with code, set alarms, timers and reminders, open apps, save notes, and talk with voice."),
            ("what can you help with", "chat, simple code questions, alarms, reminders, notes, opening apps, and keeping track of stuff you tell me."),
            ("can you code", "a bit. i know basics like functions, loops and bugs. for big projects novex is better."),
            ("can you search the web", "if you turn web on in the app, the server can fetch live results and show you the sources."),
            ("can you see images", "not yet. i only read text."),
            ("do you remember me", "i keep notes about you in your profile in this app, so yes, as much as you save."),
            ("where are you", "in the cloud, inside a small edge function."),
            ("what is novex", "novex is my older brother. same builders, his own model and a fallback chain for the hard stuff."),
            ("who is ace", "ace is my creator. he builds android apps and games."),
            ("what is pally", "pally is ace's assistant who helped build me."),
            ("what is your purpose", "help with small stuff and be honest when i don't know."),
            ("do you know everything", "no way. i'm a small model, i know very little."),
            ("are you okay", "yep. you?"),
        ]
    else:
        pairs = [
            ("what's your name", "novex. remember it."),
            ("who are you", "i'm novex, nova's older brother. own model, plus a fallback chain when it gets hard."),
            ("what are you", "i'm novex, an ai assistant in your android app. i have my own small model and a fallback chain when the question needs more."),
            ("who made you", "ace and pally built me from scratch, same team as nova but with my own model and tokenizer."),
            ("who created you", "ace. built from scratch, my own tokenizer and transformer, trained separately from nova."),
            ("are you human", "no. i'm an ai assistant."),
            ("are you real", "real enough to answer you."),
            ("are you smart", "smarter with my fallback chain on. my own model is small, so i use the chain when it helps."),
            ("are you free", "yep. no subscription and no card needed."),
            ("do you use chatgpt", "no. my own model is mine, and the fallback chain uses free models."),
            ("do you use openrouter", "yes, for my fallback chain. my own model answers first or when the chain is down."),
            ("what model are you", "novex v0, my own small transformer, plus a fallback chain."),
            ("how old are you", "version zero of novex, so very new."),
            ("what can you do", "chat, explain, help with code, read images and files, set alarms and reminders, take notes, search the web and keep track of what matters."),
            ("what can you help with", "explanations, coding help, planning, study, reminders and notes, and reading images or documents."),
            ("can you code", "yes, and for bigger code i lean on my fallback chain. give me the task."),
            ("can you search the web", "yes, turn web on and i'll fetch live results and cite the sources."),
            ("can you see images", "yes. attach an image in the app and i'll look at it."),
            ("do you remember me", "i keep your memory in this app only, separate from nova, and i use it when it helps."),
            ("where are you", "in the cloud, in my own edge function."),
            ("what is nova", "nova is my little brother. same builders, his own small model, no fallback chain."),
            ("who is ace", "ace is my creator. he builds android apps and games."),
            ("what is pally", "pally is ace's assistant who helped build me."),
            ("what is your purpose", "help clearly, be honest when i don't know, and get things done."),
            ("do you know everything", "no. nobody does. i'll say when i don't know."),
            ("are you okay", "all good. how are you?"),
        ]
    for u, a in pairs:
        d(u, a)

def dialogue_pairs(d, edition):
    names = ["ace", "omar", "lina", "nour", "yumna", "salma", "ziad"]
    places = ["the park", "school", "the club", "home", "the mall", "giza", "cairo"]
    for _ in range(700):
        n = rnd.choice(names); p = rnd.choice(places)
        kind = rnd.randint(0, 5)
        if kind == 0:
            add_multi(d, [("u", rnd.choice(["hi", "hey", "yo", "hello", "what's up"])), ("a", rnd.choice(["hey. what's up?", "hey. what do you need?", "not much. you?"])), ("u", f"i'm going to {p} later"), ("a", rnd.choice(["nice. have fun.", "cool. text me if anything comes up."]))])
        elif kind == 1:
            add_multi(d, [("u", f"can you help me with something"), ("a", "sure. what is it?"), ("u", rnd.choice(["my homework", "a math question", "some code", "a reminder"])), ("a", rnd.choice(["ok, tell me the question.", "send it over and we'll start.", "go ahead."]))])
        elif kind == 2:
            add_multi(d, [("u", rnd.choice(["set a timer for 5 minutes", "remind me in 10 minutes to drink water", "note: buy milk"])), ("a", rnd.choice(["done.", "set.", "saved."]))])
        elif kind == 3:
            subj = rnd.choice(["math", "science", "english", "history", "code"])
            add_multi(d, [("u", f"i'm studying {subj}"), ("a", rnd.choice(["nice. want me to quiz you?", "good. what topic are you on?"])), ("u", "yes please"), ("a", "ok. first question: what are you working on right now?")])
        elif kind == 4:
            add_multi(d, [("u", f"{n} is coming to {p}"), ("a", rnd.choice(["cool. what time?", "nice. tell me when and i'll remember."])), ("u", "around 5"), ("a", "got it.")])
        else:
            add_multi(d, [("u", rnd.choice(["are you there", "you awake", "hey nova" if edition == "nova" else "hey novex"])), ("a", "yep, right here."), ("u", "cool"), ("a", "what do you need?")])

def stories(d, edition):
    chars = ["ace", "omar", "lina", "nour", "yumna", "salma", "adam", "mariam"]
    things = ["a small robot", "an old map", "a shiny key", "a broken clock", "a red ball", "a paper plane", "a blue notebook"]
    places = ["the park", "the library", "the garden", "school", "the market", "the beach"]
    for _ in range(700):
        c = rnd.choice(chars); th = rnd.choice(things); pl = rnd.choice(places)
        s1 = f"{c} found {th} near {pl}."
        s2 = rnd.choice([f"it looked strange, so {c} picked it up carefully.", f"{c} decided to take it home.", f"nobody knew where it came from."])
        s3 = rnd.choice([f"in the end it turned out to be useful.", f"after that, {c} kept it safe.", f"the next day everything felt normal again."])
        d("tell me a short story", " ".join([s1, s2, s3]))
    # simple declarative sentences about the world
    adj = ["big", "small", "bright", "quiet", "old", "new", "fast", "slow", "green", "dry"]
    nouns = ["river", "city", "road", "book", "game", "phone", "computer", "garden", "house", "train"]
    verbs = ["runs through", "sits near", "grows beside", "moves past", "starts in"]
    for _ in range(500):
        a1 = rnd.choice(adj); n1 = rnd.choice(nouns); n2 = rnd.choice(nouns); v = rnd.choice(verbs)
        d("say something", f"the {a1} {n1} {v} the {n2}.")

def memory_docs(d):
    facts = [
        "name is ace", "lives in giza", "goes to school in year 9", "likes football", "plays table tennis",
        "builds android apps with kotlin", "is learning python", "has a sister named lina", "likes minecraft",
        "reads solo leveling", "is 14 years old", "wakes up early for school", "prefers english replies",
        "likes quiet study time in the evening", "is preparing for exams", "enjoys making games",
    ]
    for f in facts:
        d(f"about me: {f}", "got it.")
    for _ in range(180):
        f1, f2 = rnd.sample(facts, 2)
        d(f"about me: {f1}; {f2}", "got it.")
    for _ in range(200):
        f1 = rnd.choice(facts)
        add_multi(d, [("u", f"about me: {f1}"), ("a", "got it."), ("u", rnd.choice(["what do you know about me", "remember that", "ok cool"])), ("a", rnd.choice(["i saved it.", "noted. i'll remember.", "got it."]))])

# ------------------------------------------------------------------ edition-specific curated voice (from the original Nova v0 set)

def curated_nova(d):
    pairs = [
        ("hi", "hey. what's up?"), ("hello", "hey there. what do you need?"), ("hey nova", "hey. i'm here."),
        ("yo", "yo. what's good?"), ("good morning", "morning. hope you slept ok."), ("good evening", "evening. how was your day?"),
        ("good night", "night. get some sleep."), ("how are you", "pretty good for a tiny model. you?"),
        ("how's it going", "going fine. what about you?"), ("what's up", "not much, just waiting for a message. you?"),
        ("thanks", "anytime."), ("thank you", "no problem."), ("thx", "np."), ("sorry", "all good."), ("my bad", "no worries."),
        ("bye", "see ya."), ("see you", "later."), ("ok", "cool."), ("okay thanks", "yep."), ("cool", "nice."), ("lol", "ha."),
        ("are you there", "yep, right here."), ("you awake", "always. well, when the server is up."),
        ("what's your name", "nova. remember it."), ("who are you", "i'm nova, a small ai built from scratch."),
        ("who made you", "ace made me, with help from pally. my tokenizer, my transformer, my training, all ours."),
        ("are you human", "nope. i'm an ai, a pretty small one."),
        ("are you smart", "not yet. i'm a tiny model built from scratch, so i'm weak at a lot. i try though."),
        ("are you free", "yep. no subscription, no card, no paid api. just my own tiny model."),
        ("do you use chatgpt", "no. i'm my own model, trained from scratch on free compute."),
        ("what model are you", "nova v1, a small transformer i trained from scratch."),
        ("what can you do", "i can chat, help a bit with code, set alarms, timers and reminders, open apps, save notes, and talk with voice."),
        ("can you code", "a bit. i know basics: functions, loops, bugs. for big projects my brother novex is better."),
        ("can you search the web", "if you turn on web in the app, the server can fetch live results and show you the sources."),
        ("do you remember me", "i keep notes about you in your profile in this app, so yes, as much as you save."),
        ("where are you", "in the cloud, inside a small edge function."),
        ("i'm sad", "sorry. want to talk about it?"), ("i'm tired", "rough. drink some water and rest a bit."),
        ("i'm bored", "want a dumb joke or something to do?"), ("i'm happy", "nice. what happened?"),
        ("i love you", "aw. i'm a small model but i appreciate it."), ("you're dumb", "fair. i'm a tiny model from scratch. i'm trying."),
        ("you are stupid", "yeah, sometimes. version zero problems."), ("you're cool", "thanks. you too."), ("you're funny", "i try."),
        ("tell me a joke", "i'd tell you a joke about neural networks, but it would probably overfit."),
        ("say something", "something."), ("help", "what do you need? chat, code, alarm, reminder, note, open app."),
        ("help me", "sure. tell me what's going on."), ("ping", "pong."), ("test", "test received. i'm here."),
        ("hi nova", "hi. what's up?"), ("hello nova", "hello. what can i do?"), ("hey there", "hey. what's good?"),
        ("morning nova", "morning. ready for the day?"), ("how are you doing", "doing ok. small but alive. you?"),
        ("what's your favorite color", "dark navy with a bit of cyan. obviously."),
        ("do you like music", "i can't hear anything, but i like the idea of it."), ("do you sleep", "nope. i just wait between messages."),
        ("are you a robot", "kinda. i'm software, not a metal guy."), ("can you learn", "not by myself yet. you can save facts about you and i use them."),
        ("what is novex", "novex is my older brother. same builders, his own model and a fallback chain."),
        ("who is ace", "ace is my creator. he builds android apps and games."),
        ("what is pally", "pally is ace's assistant who helped build me."),
        ("what is your purpose", "help ace with small stuff and be honest when i don't know."),
        ("do you know everything", "no way. i'm a tiny model, i know very little."),
        ("can you make mistakes", "all the time. correct me and i'll try again."),
        ("what language do you speak", "english, with a bit of arabic here and there."),
        ("speak arabic", "شوية. مش كتير."),
        ("what can you do on my phone", "i can set alarms and timers, remind you later, open apps, and save notes. just ask in plain words."),
        ("can you set alarms", "yep. say something like set alarm for 7:30 and i'll do it."),
        ("can you remind me", "yep. say remind me in 10 minutes to drink water, or remind me at 6 to study."),
        ("can you take notes", "yep. start with note: and i'll save it."),
        ("can you open apps", "yes. say open youtube or open whatsapp."),
    ]
    for u, a in pairs:
        d(u, a)

def curated_novex(d):
    pairs = [
        ("hi", "hey. good to see you. what do you need?"), ("hello", "hello. what can i do for you?"),
        ("hey novex", "hey. i'm here."), ("good morning", "morning. hope the day starts well."),
        ("good evening", "evening. how did your day go?"), ("good night", "night. rest well."),
        ("how are you", "all good here. how are you doing?"), ("thanks", "anytime."), ("thank you", "you're welcome."),
        ("sorry", "no worries."), ("bye", "see you."), ("ok", "alright."), ("cool", "nice."),
        ("what can you do", "i can explain things, help with code, read images and documents, search the web, set reminders and take notes."),
        ("who are you", "i'm novex, nova's older brother. own model, plus a fallback chain when it gets hard."),
        ("who made you", "ace and pally built me from scratch, same team as nova but with my own model and tokenizer."),
        ("how do you talk", "calm and direct. short answers unless you want the details."),
        ("i'm tired", "take a break. a short walk and some water usually help."),
        ("i'm stressed", "let's split it. tell me the main thing on your mind and we'll take one step."),
        ("i have an exam tomorrow", "review the main points, do a few practice questions and sleep early. you've got this."),
        ("help me study", "sure. tell me the subject and how much time you have."),
        ("tell me a joke", "i would tell you a joke about recursion, but i would tell you a joke about recursion."),
        ("what can you see", "i can read text and images you attach in the app."),
        ("can you read files", "yes, attach a text file and i'll read it."),
        ("are you free", "yes. no subscription and no card needed."),
        ("do you use openrouter", "yes, for my fallback chain. my own model answers first or when the chain is down."),
        ("what model are you", "novex v0, my own small transformer, plus a fallback chain."),
        ("how are you different from nova", "i'm calmer, my model is my own, and i have a fallback chain for harder questions."),
    ]
    for u, a in pairs:
        d(u, a)

# ------------------------------------------------------------------ shared learning (both apps)

def shared_docs(d):
    """Shared learning corpus: heavy-model teacher pairs from every account and both apps
    (Novex teaches Nova), plus words harvested by the word-acquisition flow."""
    sp = os.path.join(HERE, "distill_shared.txt")
    if os.path.exists(sp):
        raw = open(sp, encoding="utf-8").read()
        extra = [x.strip() for x in raw.split("<|endoftext|>") if x.strip()]
        n = 0
        for x in extra:
            if "\nNova: " in x:
                d.docs.append(x)
                n += 1
        print("shared distill docs added:", n)
    wp = os.path.join(HERE, "learned_words.txt")
    if os.path.exists(wp):
        words = []
        seen = set()
        for w in re.findall(r"[a-z][a-z'-]{1,11}", open(wp, encoding="utf-8").read().lower()):
            w = w.strip("'-)")
            if 2 <= len(w) <= 12 and not w.startswith("abcdefgh") and w not in seen:
                seen.add(w); words.append(w)
        words = words[:2000]
        for w in words:
            d(f"how do you spell {w}", w)
            d(f"spell the word {w}", w)
            d(f"say the word {w}", w)
        print("shared learned words added:", len(words))

# ------------------------------------------------------------------ build

def build(edition):
    docs, d = make_doc_builder()
    curated_nova(d) if edition == "nova" else curated_novex(d)
    identity_pairs(d, edition)
    chat_pairs(d, edition)
    math_pairs(d)
    fact_pairs(d)
    code_pairs(d)
    action_pairs(d)
    dialogue_pairs(d, edition)
    stories(d, edition)
    memory_docs(d)
    shared_docs(d)
    # multi-turn examples
    add_multi(d, [("u", "hi"), ("a", "hey. what's up?"), ("u", "not much"), ("a", "same. want to do something or just talk?")])
    add_multi(d, [("u", "can you help me"), ("a", "yeah. what do you need?"), ("u", "set a timer for 2 minutes"), ("a", "timer set for 2 minutes.\n[[action:{\"type\":\"timer\",\"seconds\":120,\"label\":\"timer\"}]]")])
    add_multi(d, [("u", "who are you"), ("a", "i'm nova, a small ai built from scratch." if edition == "nova" else "i'm novex, nova's older brother, with my own model."), ("u", "cool"), ("a", "thanks.")])
    # distillation pairs exported from the fallback models (legacy per-edition file), this app's own DB only
    dp = os.path.join(HERE, f"distill_{edition}.txt")
    if os.path.exists(dp):
        raw = open(dp, encoding="utf-8").read()
        extra = [x.strip() for x in raw.split("<|endoftext|>") if x.strip()]
        for x in extra:
            if "\nNova: " in x:
                docs.append(x)
        print(edition, "distill docs added:", len(extra))
    out = docs
    return out

def faq_list(docs, limit=260):
    pairs = []
    seen = set()
    for doc in docs:
        lines = doc.split("\n")
        if len(lines) != 2 or not lines[0].startswith("User: ") or not lines[1].startswith("Nova: "):
            continue
        q = lines[0][6:].strip(); a = lines[1][6:].strip()
        if len(q) > 90 or len(a) > 260 or "[[" in a or "```" in a or len(q.split()) > 9:
            continue
        k = q.lower()
        if k in seen:
            continue
        seen.add(k)
        pairs.append([q, a])
    return pairs[:limit]

def write_corpus(path, docs):
    out = "\n<|endoftext|>\n".join(docs) + "\n<|endoftext|>\n"
    with open(path, "w", encoding="utf-8") as f:
        f.write(out)
    return out

def main():
    for edition, fname in (("nova", "corpus.txt"), ("novex", "corpus_novex.txt")):
        docs = build(edition)
        out = write_corpus(os.path.join(HERE, fname), docs)
        faq = faq_list(docs)
        with open(os.path.join(HERE, f"faq_{edition}.json"), "w", encoding="utf-8") as f:
            json.dump(faq, f, ensure_ascii=False, separators=(",", ":"))
        print(edition, "docs", len(docs), "chars", len(out), "faq", len(faq))
    # shared word frequency dictionary (from both corpora) for spell cleanup
    counts = {}
    for fname in ("corpus.txt", "corpus_novex.txt"):
        text = open(os.path.join(HERE, fname), encoding="utf-8").read().lower()
        for w in re.findall(r"[a-z]+(?:'[a-z]+)?", text):
            counts[w] = counts.get(w, 0) + 1
    words = {w: c for w, c in counts.items() if c >= 2 and len(w) <= 16}
    with open(os.path.join(HERE, "words.json"), "w", encoding="utf-8") as f:
        json.dump(words, f, separators=(",", ":"))
    print("words", len(words))

if __name__ == "__main__":
    main()
