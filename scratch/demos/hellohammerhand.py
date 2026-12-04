from jinja2 import Environment, FileSystemLoader
from apexdev.codesmithy.hammerhand import HammerHandRenderer, Hello



if __name__ == "__main__":
    renderer = HammerHandRenderer("./var/templates")
    template = renderer.get_template("hello_world")
    hello_component = Hello(name="World")
    rendered_output = template.render(Hello=hello_component)
    print(rendered_output)