import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';

class PersonAvatar extends StatelessWidget {
  final Person person;

  const PersonAvatar({super.key, required this.person});

  @override
  Widget build(BuildContext context) {
            return CircleAvatar(
              backgroundColor: Theme.of(context).colorScheme.secondaryContainer,
              child: Text(
                  //here the name should be returned from a current user
                  person.name!.substring(0, 1),
                  style: Theme.of(context)
                      .textTheme
                      .titleMedium!
                      .copyWith(color: Theme.of(context).colorScheme.onSecondaryContainer)
                      ));
          }
        }
