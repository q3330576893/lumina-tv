package com.lumina.tv

internal object NavigationStackChecks {
    fun run() {
        val stack = NavigationStack("home")
        val home = stack.current
        stack.push("search")
        val search = stack.current
        val saved = mutableSetOf(search.id)
        repeat(200) {
            stack.push("detail")
            val detail = stack.current
            check(detail.id != search.id && stack.contains(search))
            saved.add(detail.id)
            check(saved.remove(stack.pop("home")))
            check(!stack.contains(detail) && stack.current == search)
        }
        check(saved == setOf(search.id))
        check(stack.pop("home") == search.id && stack.current == home)
        stack.push("search")
        val secondSearch = stack.current
        check(secondSearch.id != search.id)
        stack.push("search")
        val thirdSearch = stack.current
        check(stack.replaceRoot("home").toSet() == setOf(home.id, secondSearch.id, thirdSearch.id))
        val newHome = stack.current
        check(newHome != home && !stack.contains(home))
        check(stack.replaceCurrent("home") == newHome.id && stack.current != newHome)
    }
}
